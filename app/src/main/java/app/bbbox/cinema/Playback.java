package app.bbbox.cinema;

import android.content.Context;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Surface;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.common.text.Cue;
import androidx.media3.common.text.CueGroup;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The player outlives each individual display surface. All ExoPlayer calls are on the UI thread. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class Playback implements Player.Listener, VideoLayer.Listener {
    interface Host {
        void refresh();
        void mediaError(String message);
        void onEnded();
        void notifyUser(String text);
    }

    record Track(String title, int type, Tracks.Group group, int index, boolean selected) {}

    private final Context context;
    private final Host host;
    private final Projection projection;
    private final Library library;
    private final ExoPlayer player;
    private VideoLayer owner;
    private boolean released, readyOnce;
    // A seek to the end can deliver READY before ENDED. Only that jump should
    // suppress the end menu. Natural completion after an ordinary skip still shows it.
    private enum Skip { NONE, BUFFERING, TO_END }
    private Skip pendingSkip = Skip.NONE;
    MediaRef item;
    String subtitle = "", error = "";
    int videoWidth, videoHeight;

    Playback(Context context, Host host, Projection projection, Library library) {
        this.context = context.getApplicationContext();
        this.host = host;
        this.projection = projection;
        this.library = library;
        DefaultRenderersFactory renderers = new DefaultRenderersFactory(this.context)
                .setEnableDecoderFallback(true);
        player = new ExoPlayer.Builder(this.context, renderers).build();
        player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true);
        player.setHandleAudioBecomingNoisy(true);
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                .setPreferredTextLanguage("zh").build());
        player.addListener(this);
    }

    void open(MediaRef next, SmbShare.Account account, Projection.Mode requested) {
        save();
        pendingSkip = Skip.NONE;
        item = next;
        readyOnce = false;
        error = "";
        subtitle = "";
        videoWidth = videoHeight = 0;
        Library.Recent recent = library.find(item);
        projection.setMode(requested != null ? requested
                : (recent != null ? recent.mode() : Projection.detect(next.name())));
        projection.videoAspect = Projection.ASPECT;
        Uri uri;
        DataSource.Factory data;
        if (item.remote()) {
            // The data source, not the URL, owns the SMB credentials and exact path.
            uri = new Uri.Builder().scheme("smb").authority(next.origin()).appendPath(next.name()).build();
            data = () -> new SmbShare.Stream(account, next.path());
        } else {
            uri = Uri.parse(next.path());
            data = new DefaultDataSource.Factory(context);
        }

        long resume = recent != null && recent.position() >= 2500 ? recent.position() : 0;
        ProgressiveMediaSource source = new ProgressiveMediaSource.Factory(data)
                .createMediaSource(MediaItem.fromUri(uri));
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                .clearOverrides().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build());
        player.setMediaSource(source, resume);
        player.prepare();
        player.play();
        host.refresh();
        if (resume > 0) host.notifyUser("从 " + Formats.time(resume) + " 继续播放");
    }

    void toggle() {
        if (item == null) return;
        if (!error.isEmpty()) {
            error = "";
            player.prepare();
            player.play();
        } else if (ended()) {
            pendingSkip = Skip.NONE;
            player.seekTo(0);
            player.play();
        } else if (player.getPlayWhenReady()) player.pause();
        else player.play();
        host.refresh();
    }

    void pause() { if (item != null) player.pause(); }
    void play() { if (item != null && !ended() && error.isEmpty()) player.play(); }
    boolean playing() { return item != null && !ended() && error.isEmpty() && player.getPlayWhenReady(); }
    boolean ended() { return player.getPlaybackState() == Player.STATE_ENDED; }
    boolean loading() { return item != null && player.getPlaybackState() == Player.STATE_BUFFERING; }
    long position() { return item == null ? 0 : Math.max(0, player.getCurrentPosition()); }
    long duration() { return item == null ? 0 : Math.max(0, player.getDuration()); }
    long buffered() { return item == null ? 0 : Math.max(0, player.getBufferedPosition()); }
    float speed() { return player.getPlaybackParameters().speed; }
    void speed(float speed) { player.setPlaybackSpeed(speed); }

    boolean skipping() { return pendingSkip != Skip.NONE; }

    void skip(int seconds) { seek(position() + seconds * 1000L, true); }

    void seek(long pos) { seek(pos, false); }

    private void seek(long pos, boolean quiet) {
        if (item == null || duration() == 0) return;
        if (!player.isCurrentMediaItemSeekable()) {
            host.notifyUser("此视频暂不支持跳转");
            return;
        }
        boolean replay = ended();
        long target = Math.max(0, Math.min(pos, duration()));
        pendingSkip = !quiet ? Skip.NONE : target == duration() ? Skip.TO_END : Skip.BUFFERING;
        player.seekTo(target);
        if (pendingSkip == Skip.BUFFERING && !loading()) pendingSkip = Skip.NONE;
        if (replay) player.play();
        host.refresh();
    }

    void save() {
        if (!released && item != null && readyOnce) {
            library.remember(item, position(), duration(), projection.mode, ended(), videoWidth);
        }
    }

    void stop() {
        save();
        pendingSkip = Skip.NONE;
        item = null;
        // The saved movie retains its format. The library has no stereo source.
        projection.setMode(Projection.Mode.FLAT);
        subtitle = error = "";
        player.stop();
        player.clearMediaItems();
        projection.videoAspect = Projection.ASPECT;
    }

    void release() {
        if (released) return;
        save();
        released = true;
        player.removeListener(this);
        player.release();
    }

    @Override public void onPlayerError(PlaybackException exception) {
        if (item == null) return;
        pendingSkip = Skip.NONE;
        if (item.remote() && SmbShare.loginRejected(exception)) {
            Library.Source source = library.source(item.origin());
            if (source != null) library.forgetPassword(source);
        }
        String reason = switch (exception.errorCode) {
            case PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ->
                    "设备无法解码此视频，请检查编码格式和分辨率。";
            case PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
                    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ->
                    "容器不受支持或文件已损坏，请换一个视频。";
            default -> item.remote() ? SmbShare.message(exception) :
                    "无法读取视频，请检查文件是否存在，或重新选择文件授权。";
        };
        error = reason;
        host.mediaError(reason);
    }

    static boolean noPlayableTrack(Tracks tracks, @C.TrackType int type) {
        // Media3 can select a track above the decoder's advertised limits (e.g. 8K HEVC).
        // Once selected, let the decoder try it and report actual failures via onPlayerError.
        return tracks.containsType(type) && !tracks.isTypeSelected(type) && !tracks.isTypeSupported(type);
    }

    @Override public void onPlaybackStateChanged(int state) {
        if (item == null || released) return;
        if (state == Player.STATE_READY) {
            if (!readyOnce) {
                readyOnce = true;
                save();
            }
            Tracks tracks = player.getCurrentTracks();
            if (!skipping() && noPlayableTrack(tracks, C.TRACK_TYPE_AUDIO))
                host.notifyUser("设备不支持当前音频编码");
            if (noPlayableTrack(tracks, C.TRACK_TYPE_VIDEO)) {
                error = "设备不支持当前视频编码或分辨率。";
                player.pause();
                host.mediaError(error);
            }
        }
        if (state == Player.STATE_ENDED) {
            save();
            host.onEnded();
        }
        if (state == Player.STATE_IDLE || state == Player.STATE_ENDED ||
                (state == Player.STATE_READY && pendingSkip == Skip.BUFFERING)) pendingSkip = Skip.NONE;
        host.refresh();
    }

    @Override public void onPlayWhenReadyChanged(boolean playWhenReady, int reason) {
        if (!released && item != null) host.refresh();
    }

    @Override public void onVideoSizeChanged(VideoSize size) {
        if (size.width <= 0 || size.height <= 0 || item == null) return;
        videoWidth = size.width;
        videoHeight = size.height;
        projection.videoAspect = size.width * size.pixelWidthHeightRatio / size.height;
        host.refresh();
    }

    @Override public void onCues(CueGroup cues) {
        List<String> parts = new ArrayList<>();
        for (Cue cue : cues.cues) if (cue.text != null) parts.add(cue.text.toString());
        subtitle = TextUtils.join("\n", parts);
        if (!released) host.refresh();
    }

    List<Track> tracks(int type) {
        List<Track> list = new ArrayList<>();
        for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
            if (group.getType() != type) continue;
            for (int i = 0; i < group.length; i++) {
                if (!group.isTrackSupported(i)) continue;
                Format f = group.getTrackFormat(i);
                String lang = f.language == null || f.language.equals("und") ? "" :
                        Locale.forLanguageTag(f.language).getDisplayLanguage(Locale.SIMPLIFIED_CHINESE);
                String label = !TextUtils.isEmpty(f.label) ? f.label : lang;
                if (TextUtils.isEmpty(label)) label = (type == C.TRACK_TYPE_AUDIO ? "音轨 " : "字幕 ") + (list.size()+1);
                if (type == C.TRACK_TYPE_AUDIO && f.channelCount > 0) label += " · " + f.channelCount + " 声道";
                list.add(new Track(label, type, group, i, group.isTrackSelected(i)));
            }
        }
        return list;
    }

    void select(int type, Track track) {
        TrackSelectionParameters.Builder params = player.getTrackSelectionParameters().buildUpon()
                .clearOverridesOfType(type).setTrackTypeDisabled(type, track == null);
        if (track != null) params.setOverrideForType(new TrackSelectionOverride(
                track.group().getMediaTrackGroup(), track.index()));
        if (type == C.TRACK_TYPE_TEXT) subtitle = "";
        player.setTrackSelectionParameters(params.build());
        host.refresh();
    }

    @Override public void attachVideo(VideoLayer newOwner, Surface surface) {
        if (released) return;
        owner = newOwner;
        player.setVideoSurface(surface);
    }

    @Override public void detachVideo(VideoLayer oldOwner) {
        if (oldOwner != owner || released) return;
        owner = null;
        player.clearVideoSurface();
    }

    @Override public void rendererFailed(VideoLayer owner, String message) {
        pause();
        error = "无法创建视频画面，请重新连接显示器。";
        host.mediaError(error);
    }
}

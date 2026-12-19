package app.bbbox.cinema;

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@OptIn(markerClass = UnstableApi.class)
@RunWith(AndroidJUnit4.class)
public class PlaybackTracksTest {
    private static final Format VIDEO = new Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_H265).setCodecs("hvc1.2.4.L183.90")
            .setWidth(8192).setHeight(4096).setFrameRate(60000f / 1001).build();
    private static final Format AUDIO = new Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_AAC).build();

    private static Tracks.Group group(Format format, @C.FormatSupport int support, boolean selected) {
        return new Tracks.Group(new TrackGroup(format), false, new int[]{support}, new boolean[]{selected});
    }

    @Test public void selected8kHevcBeyondAdvertisedLimitsCanKeepPlaying() {
        Tracks tracks = new Tracks(Arrays.asList(
                group(VIDEO, C.FORMAT_EXCEEDS_CAPABILITIES, true),
                group(AUDIO, C.FORMAT_HANDLED, true)));
        assertFalse(tracks.isTypeSupported(C.TRACK_TYPE_VIDEO));
        assertTrue(tracks.isTypeSelected(C.TRACK_TYPE_VIDEO));
        assertFalse(Playback.noPlayableTrack(tracks, C.TRACK_TYPE_VIDEO));
    }

    @Test public void audioSelectionAloneCannotMaskMissingVideoDecoder() {
        for (int support : new int[]{C.FORMAT_UNSUPPORTED_TYPE, C.FORMAT_UNSUPPORTED_SUBTYPE,
                C.FORMAT_UNSUPPORTED_DRM, C.FORMAT_EXCEEDS_CAPABILITIES}) {
            Tracks tracks = new Tracks(Arrays.asList(group(VIDEO, support, false),
                    group(AUDIO, C.FORMAT_HANDLED, true)));
            assertTrue(Playback.noPlayableTrack(tracks, C.TRACK_TYPE_VIDEO));
        }
    }

    @Test public void missingOrSupportedButUnselectedTrackDoesNotTriggerWarning() {
        Tracks tracks = new Tracks(Arrays.asList(group(AUDIO, C.FORMAT_HANDLED, false)));
        assertFalse(Playback.noPlayableTrack(tracks, C.TRACK_TYPE_VIDEO));
        assertFalse(Playback.noPlayableTrack(tracks, C.TRACK_TYPE_AUDIO));
        assertFalse(Playback.noPlayableTrack(Tracks.EMPTY, C.TRACK_TYPE_VIDEO));
    }

    @Test public void onlyWarnAboutAudioWhenNoTrackCanPlay() {
        Tracks selected = new Tracks(Arrays.asList(group(AUDIO, C.FORMAT_EXCEEDS_CAPABILITIES, true)));
        Tracks unsupported = new Tracks(Arrays.asList(group(AUDIO, C.FORMAT_UNSUPPORTED_TYPE, false)));
        assertFalse(Playback.noPlayableTrack(selected, C.TRACK_TYPE_AUDIO));
        assertTrue(Playback.noPlayableTrack(unsupported, C.TRACK_TYPE_AUDIO));
    }
}

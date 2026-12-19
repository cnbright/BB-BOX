package app.bbbox.cinema;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.provider.OpenableColumns;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Source bookmarks and the last 32 playback positions. No media scanning or broad storage access. */
final class Library {
    record Source(String id, String label, String location, String login, String secret) {
        boolean remote() { return id.startsWith("smb-"); }
        String detail() { return remote() ? location : "本地文件夹"; }
        String authKey() { return id + "\n" + location + "\n" + login; }
        static Source remote(String label, ShareAddress address, String login) {
            return new Source("smb-" + UUID.randomUUID(), label.isEmpty() ? address.share() : label,
                    address.external(), login, "");
        }
    }

    record Recent(MediaRef item, long position, long duration, Projection.Mode mode, int videoWidth) {
        String detail() {
            return (item.remote() ? "局域网" : "本地") + "   ·   " + mode.title +
                    (position > 0 ? "   ·   " + Formats.time(position) : "");
        }
    }

    private static final String KEY_ALIAS = "bbbox-smb-v1";
    private final SharedPreferences prefs;
    private final ContentResolver resolver;
    private final List<Source> sources = new ArrayList<>();
    private final Map<String, String> sessionPasswords = new HashMap<>();
    final List<Recent> history = new ArrayList<>();

    Library(Context context) {
        resolver = context.getContentResolver();
        prefs = context.getSharedPreferences("cinema", Context.MODE_PRIVATE);
        for (JSONObject j : readArray("sources")) {
            try {
                sources.add(new Source(j.getString("id"), j.getString("name"), j.getString("url"),
                        j.optString("user"), j.optString("secret")));
            } catch (JSONException ignored) { }
        }
        for (JSONObject j : readArray("history")) {
            try {
                MediaRef item = new MediaRef(j.getString("id"), j.getString("path"),
                        j.getString("name"), j.optLong("size"), false);
                history.add(new Recent(item, j.optLong("pos"), j.optLong("duration"),
                        Projection.Mode.valueOf(j.optString("mode", "FLAT")), j.optInt("width", 0)));
            } catch (JSONException | IllegalArgumentException ignored) { }
        }
    }

    private List<JSONObject> readArray(String name) {
        List<JSONObject> result = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(prefs.getString(name, "[]"));
            for (int i = 0; i < array.length(); i++) result.add(array.getJSONObject(i));
        } catch (JSONException ignored) { }
        return result;
    }

    boolean showContinueOnHome() {
        return prefs.getBoolean("showContinueOnHome", true);
    }

    void setShowContinueOnHome(boolean show) {
        prefs.edit().putBoolean("showContinueOnHome", show).apply();
    }

    Recent homeRecent() {
        return showContinueOnHome() && !history.isEmpty() ? history.get(0) : null;
    }

    void loadOptions(Projection p) {
        p.setIpd(prefs.getFloat("ipd", 64));
        p.zoom = Projection.clamp(prefs.getFloat("zoom", 1), Projection.MIN_ZOOM, Projection.MAX_ZOOM);
        p.fov = Projection.clamp(prefs.getFloat("fov", 85), Projection.MIN_FOV, Projection.MAX_FOV);
        p.swap = prefs.getBoolean("swap", false);
        try {
            p.packing = Projection.Packing.valueOf(prefs.getString("packing", "AUTO"));
            p.output = Projection.Output.valueOf(prefs.getString("output", "AUTO"));
        } catch (IllegalArgumentException ignored) { }
    }

    void saveOptions(Projection p) {
        prefs.edit().putFloat("ipd", p.ipd).putFloat("zoom", p.zoom).putFloat("fov", p.fov)
                .putBoolean("swap", p.swap).putString("packing", p.packing.name())
                .putString("output", p.output.name()).apply();
    }

    Source source(String id) {
        for (Source source : sources) if (source.id().equals(id)) return source;
        return null;
    }

    List<Source> sources(boolean remote) {
        List<Source> list = new ArrayList<>();
        for (Source s : sources) if (s.remote() == remote) list.add(s);
        return list;
    }

    private void saveSources() {
        JSONArray array = new JSONArray();
        try {
            for (Source s : sources) {
                array.put(new JSONObject().put("id", s.id()).put("name", s.label())
                        .put("url", s.location()).put("user", s.login()).put("secret", s.secret()));
            }
        } catch (JSONException e) { throw new IllegalStateException(e); }
        prefs.edit().putString("sources", array.toString()).apply();
    }

    Source addFolder(Uri tree, String label) {
        for (Source s : sources) if (s.location().equals(tree.toString())) return s;
        Source item = new Source("dir-" + UUID.randomUUID(), label, tree.toString(), "", "");
        sources.add(0, item);
        saveSources();
        return item;
    }

    // Keep history and the encrypted password's AAD associated with the same
    // bookmark when the user selects a previously added share again.
    Source prepareServer(String label, ShareAddress address, String login) {
        String url=address.external();
        for (Source s:sources) {
            if (s.remote() && s.location().equals(url) && s.login().equals(login))
                return new Source(s.id(), label.isEmpty() ? s.label() : label, url, login, "");
        }
        return Source.remote(label,address,login);
    }

    Source addServer(Source source, String password, String sealed) {
        Source saved = new Source(source.id(), source.label(), source.location(), source.login(), sealed);
        sources.removeIf(s -> s.id().equals(saved.id()));
        sources.add(0, saved);
        sessionPasswords.put(saved.id(), password);
        saveSources();
        return saved;
    }

    void unlock(Source source, String password) {
        sessionPasswords.put(source.id(), password);
    }

    // A rejected saved password must not be automatically retried. Unlock replaces
    // this null marker. Ordinary network failures leave the session alone.
    void forgetPassword(Source source) {
        if (!source.login().isEmpty()) sessionPasswords.put(source.id(), null);
    }

    void remove(Source source) {
        sources.removeIf(s -> s.id().equals(source.id()));
        sessionPasswords.remove(source.id());
        history.removeIf(recent -> recent.item().origin().equals(source.id()));
        saveSources();
        saveHistory();
        if (!source.remote()) {
            try {
                resolver.releasePersistableUriPermission(Uri.parse(source.location()),
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (SecurityException ignored) { }
        }
    }

    Recent find(MediaRef media) {
        for (Recent recent : history) if (recent.item().same(media)) return recent;
        return null;
    }

    void remember(MediaRef item, long position, long duration, Projection.Mode mode, boolean ended, int videoWidth) {
        if (item == null) return;
        history.removeIf(r -> r.item().same(item));
        long pos = ended || (duration > 0 && duration - position < 2000) ? 0 : Math.max(0, position);
        history.add(0, new Recent(item, pos, Math.max(0, duration), mode, videoWidth));
        while (history.size() > 32) history.remove(history.size() - 1);
        saveHistory();
    }

    void clearHistory() {
        history.clear();
        saveHistory();
    }

    private void saveHistory() {
        JSONArray array = new JSONArray();
        try {
            for (Recent r : history) {
                MediaRef m = r.item();
                array.put(new JSONObject().put("id", m.origin()).put("name", m.name())
                        .put("path", m.path()).put("size", m.size()).put("pos", r.position())
                        .put("duration", r.duration()).put("mode", r.mode().name()).put("width", r.videoWidth()));
            }
        } catch (JSONException e) { throw new IllegalStateException(e); }
        prefs.edit().putString("history", array.toString()).apply();
    }

    /** Read the document provider on a worker thread. Persist only the user's selected tree. */
    MediaRef describe(Uri document) throws FileNotFoundException {
        try (Cursor c = resolver.query(document,
                new String[] { OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE }, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String title = c.getString(0);
                return new MediaRef("file", document.toString(), title == null ? "本地视频" : title,
                        c.isNull(1) ? 0 : c.getLong(1), false);
            }
        }
        throw new FileNotFoundException("无法读取所选文件");
    }

    static Uri treeRoot(Uri tree) {
        return DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
    }

    List<MediaRef> listLocal(Source source, String relative) throws FileNotFoundException {
        Uri tree = Uri.parse(source.location());
        String parent = relative.isEmpty() ? DocumentsContract.getTreeDocumentId(tree)
                : DocumentsContract.getDocumentId(Uri.parse(relative));
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent);
        List<MediaRef> result = new ArrayList<>();
        String[] fields = { Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
                Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE };
        try (Cursor cursor = resolver.query(children, fields, null, null, null)) {
            if (cursor == null) throw new FileNotFoundException("无法读取目录");
            while (cursor.moveToNext()) {
                String name = cursor.getString(1);
                String mime = cursor.getString(2);
                boolean directory = Document.MIME_TYPE_DIR.equals(mime);
                if (name == null || name.startsWith(".") || (!directory && !Formats.isMovie(name, mime))) continue;
                Uri path = DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0));
                result.add(new MediaRef(source.id(), path.toString(), name, cursor.getLong(3), directory));
            }
        }
        return result;
    }

    static void sort(List<MediaRef> entries) {
        entries.sort(Comparator.comparing(MediaRef::folder).reversed()
                .thenComparing(MediaRef::name, String.CASE_INSENSITIVE_ORDER));
    }

    /** The UI never needs to put the password into a MediaItem or diagnostic string. */
    SmbShare.Account account(Source source) {
        String password = sessionPasswords.get(source.id());
        if (password == null && sessionPasswords.containsKey(source.id())) return null;
        if (password == null && source.login().isEmpty()) password = "";
        if (password == null && !source.secret().isEmpty()) {
            try {
                password = unseal(source);
                unlock(source, password);
            } catch (GeneralSecurityException | IOException | RuntimeException ignored) {
                return null; // Key invalidated or data restored to a different device. Prompt again.
            }
        }
        return password == null ? null : new SmbShare.Account(source.id(),
                ShareAddress.parse(source.location()), source.login(), password);
    }

    private static synchronized SecretKey key() throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.containsAlias(KEY_ALIAS)) return (SecretKey)store.getKey(KEY_ALIAS, null);
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }

    static String seal(Source s, String password) throws GeneralSecurityException, IOException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key());
        cipher.updateAAD(s.authKey().getBytes(StandardCharsets.UTF_8));
        return Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP) + "." +
                Base64.encodeToString(cipher.doFinal(password.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
    }

    private static String unseal(Source s) throws GeneralSecurityException, IOException {
        String[] parts = s.secret().split("\\.", 2);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)));
        cipher.updateAAD(s.authKey().getBytes(StandardCharsets.UTF_8));
        return new String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), StandardCharsets.UTF_8);
    }
}

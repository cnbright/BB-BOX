package app.bbbox.cinema;

/** For local files path is a document URI. Remote paths are relative to the saved share. */
record MediaRef(String origin, String path, String name, long size, boolean folder) {
    boolean remote() { return origin.startsWith("smb-"); }
    boolean same(MediaRef other) {
        return other != null && origin.equals(other.origin) && path.equals(other.path);
    }

    String detail() {
        return folder ? "文件夹" : Formats.extension(name) + "   ·   " + Formats.bytes(size);
    }
}

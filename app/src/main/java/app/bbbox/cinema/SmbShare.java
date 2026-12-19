package app.bbbox.cinema;

import android.net.Uri;

import androidx.media3.common.C;
import androidx.media3.datasource.BaseDataSource;
import androidx.media3.datasource.DataSpec;

import com.hierynomus.msdtyp.AccessMask;
import com.hierynomus.msfscc.FileAttributes;
import com.hierynomus.msfscc.fileinformation.FileIdBothDirectoryInformation;
import com.hierynomus.mssmb2.SMB2CreateDisposition;
import com.hierynomus.mssmb2.SMB2CreateOptions;
import com.hierynomus.mssmb2.SMB2ShareAccess;
import com.hierynomus.mssmb2.SMBApiException;
import com.hierynomus.smbj.SMBClient;
import com.hierynomus.smbj.SmbConfig;
import com.hierynomus.smbj.auth.AuthenticationContext;
import com.hierynomus.smbj.connection.Connection;
import com.hierynomus.smbj.session.Session;
import com.hierynomus.smbj.share.DiskShare;
import com.hierynomus.smbj.share.File;
import com.rapid7.client.dcerpc.mssrvs.ServerService;
import com.rapid7.client.dcerpc.mssrvs.dto.NetShareInfo1;
import com.rapid7.client.dcerpc.transport.SMBTransportFactories;

import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Read-only SMB2/3. A browse operation and a playback extractor never share a socket. */
final class SmbShare implements Closeable {
    private static final Pattern UNSAFE_NAME = Pattern.compile("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]");
    record Account(String id, ShareAddress address, String login, String password) {
        @Override public String toString() { return "SMB account"; }
    }

    private final SMBClient client;
    private final Account account;
    private DiskShare disk;
    private Session session;
    private Connection connection;

    private static SMBClient newClient() {
        return new SMBClient(SmbConfig.builder()
                .withTimeout(12, TimeUnit.SECONDS)
                .withSoTimeout(18, TimeUnit.SECONDS)
                .withReadBufferSize(1024 * 1024)
                .withDirectoryLeasingEnabled(false)
                .build());
    }

    private static AuthenticationContext credentials(Connection connection, String login, String password) {
        if (login.isEmpty()) {
            // Samba can accept a NULL SMB3 logon without giving SMBJ 0.15 a usable
            // session key. Use the explicit passwordless Guest context on SMB3.
            // Keep SMB2's original anonymous sessions. Never retry a rejected login.
            return connection.getNegotiatedProtocol().getDialect().isSmb3x()
                    ? AuthenticationContext.guest() : AuthenticationContext.anonymous();
        }
        int sep = login.indexOf('\\');
        String domain = sep > 0 ? login.substring(0,sep) : "";
        String user = sep > 0 ? login.substring(sep+1) : login;
        return new AuthenticationContext(user,password.toCharArray(),domain);
    }

    // Called only by an explicit login or anonymous selection for a single server.
    static List<String> folders(SmbDevice device, String login, String password) throws IOException {
        try (SMBClient client = newClient();
             Connection connection = client.connect(device.host(), device.port());
             Session session = connection.authenticate(credentials(connection,login,password))) {
            ServerService service = new ServerService(SMBTransportFactories.SRVSVC.getTransport(session));
            return diskFolders(service.getShares1());
        }
    }

    static List<String> diskFolders(List<NetShareInfo1> shares) {
        TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (NetShareInfo1 item : shares) {
            String name = item.getNetName();
            if ((item.getType() & 0xffff) == 0 && name != null && !name.endsWith("$")
                    && ShareAddress.validPart(name) && !UNSAFE_NAME.matcher(name).find())
                names.add(name);
        }
        return new ArrayList<>(names);
    }

    SmbShare(Account account) throws IOException {
        this.account = account;
        client = newClient();
        try {
            ShareAddress addr = account.address();
            connection = client.connect(addr.host(), addr.port());
            session = connection.authenticate(credentials(connection,account.login(),account.password()));
            disk = (DiskShare) session.connectShare(addr.share());
        } catch (IOException | RuntimeException e) {
            close();
            throw new IOException("无法连接共享", e);
        }
    }

    List<MediaRef> list(String relative) {
        List<MediaRef> entries = new ArrayList<>();
        String directory = account.address().path(relative);
        for (FileIdBothDirectoryInformation info : disk.list(directory)) {
            String name = info.getFileName();
            if (!ShareAddress.validPart(name) || name.startsWith(".")) continue;
            boolean folder = (info.getFileAttributes() & FileAttributes.FILE_ATTRIBUTE_DIRECTORY.getValue()) != 0;
            if (!folder && !Formats.isMovie(name, null)) continue;
            String path = relative.isEmpty() ? name : relative + "\\" + name;
            entries.add(new MediaRef(account.id(), path, name, info.getEndOfFile(), folder));
        }
        return entries;
    }

    private File openFile(String relative) {
        return disk.openFile(account.address().path(relative), EnumSet.of(AccessMask.GENERIC_READ),
                EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
                EnumSet.allOf(SMB2ShareAccess.class), SMB2CreateDisposition.FILE_OPEN,
                EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE));
    }

    static boolean loginRejected(Throwable error) {
        for (Throwable e = error; e != null; e = e.getCause()) {
            if (e instanceof SMBApiException smb) {
                String code = smb.getStatus().name();
                return code.contains("LOGON") || code.contains("PASSWORD") || code.contains("ACCOUNT");
            }
        }
        return false;
    }

    static String message(Throwable error) {
        if (loginRejected(error)) return "登录失败，请检查 SMB 用户名、域名和密码。";
        for (Throwable e = error; e != null; e = e.getCause()) {
            if (e instanceof SMBApiException smb) {
                String code = smb.getStatus().name();
                if (code.contains("ACCESS_DENIED")) return "没有读取权限，请检查共享权限或使用帐号登录。";
                if (code.contains("BAD_NETWORK_NAME")) return "找不到共享名，请检查主机地址后的第一级目录。";
                if (code.contains("NOT_FOUND") || code.contains("NO_SUCH_FILE"))
                    return "文件或目录已移动，请刷新列表。";
                return "共享访问失败 · " + code.replace("STATUS_", "");
            }
            if (e instanceof UnknownHostException) return "找不到主机，可改用局域网 IP 地址。";
            if (e instanceof SocketTimeoutException) return "连接超时，请确认手机和共享主机在同一局域网。";
            if (e instanceof ConnectException) return "无法连接，请确认主机、端口和 SMB 服务。";
        }
        return "请检查网络、共享路径和帐号，服务器需开启 SMB2 或 SMB3。";
    }

    private static void closeQuietly(AutoCloseable resource) {
        if (resource != null) {
            try { resource.close(); } catch (Exception ignored) { }
        }
    }

    @Override public void close() {
        closeQuietly(disk);
        closeQuietly(session);
        closeQuietly(connection);
        closeQuietly(client);
    }

    /** Media3 asks for small chunks. Cache a larger contiguous read and honor byte-range seeks. */
    @androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
    static final class Stream extends BaseDataSource {
        private final Account account;
        private final String relative;
        private final byte[] block = new byte[512 * 1024];
        private int cursor, available;
        private SmbShare share;
        private File file;
        private Uri uri;
        private long position, remaining;
        private boolean opened;

        Stream(Account account, String relative) {
            super(true);
            this.account = account;
            this.relative = relative;
        }

        @Override public long open(DataSpec spec) throws IOException {
            transferInitializing(spec);
            try {
                share = new SmbShare(account);
                file = share.openFile(relative);
                position = spec.position;
                long size = file.getLength();
                if (position > size) throw new EOFException("超出视频长度");
                remaining = size - position;
                if (spec.length != C.LENGTH_UNSET) remaining = Math.min(remaining, spec.length);
                available = cursor = 0;
                uri = spec.uri;
                opened = true;
                transferStarted(spec);
                return remaining;
            } catch (RuntimeException | IOException e) {
                close();
                throw new IOException("无法打开共享视频", e);
            }
        }

        @Override public int read(byte[] target, int offset, int length) throws IOException {
            if (length == 0) return 0;
            if (remaining == 0) return C.RESULT_END_OF_INPUT;
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            if (available == 0) {
                try {
                    cursor = 0;
                    available = file.read(block, position, 0, (int)Math.min(block.length, remaining));
                    if (available <= 0) throw new EOFException("共享文件提前结束");
                } catch (RuntimeException e) {
                    throw new IOException("共享连接中断", e);
                }
            }
            int n = Math.min(length, available);
            System.arraycopy(block, cursor, target, offset, n);
            cursor += n;
            available -= n;
            position += n;
            remaining -= n;
            bytesTransferred(n);
            return n;
        }

        @Override public Uri getUri() { return uri; }

        @Override public void close() {
            closeQuietly(file);
            closeQuietly(share);
            share = null;
            file = null;
            uri = null;
            if (opened) {
                opened = false;
                transferEnded();
            }
        }
    }
}

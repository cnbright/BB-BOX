package app.bbbox.cinema;

import java.io.IOException;

/** Android substitute for the RPC library's unavailable java.rmi exception. */
public final class RpcDecodingException extends IOException {
    public RpcDecodingException(String message) { super(message); }
    public RpcDecodingException(String message, Exception cause) { super(message,cause); }
}

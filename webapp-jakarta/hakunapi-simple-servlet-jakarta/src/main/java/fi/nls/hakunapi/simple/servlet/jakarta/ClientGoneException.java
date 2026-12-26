package fi.nls.hakunapi.simple.servlet.jakarta;

import java.io.IOException;

/**
 * The response could not be written: usually the client has closed the connection, as a map does when it is moved. Not a
 * failure of ours, and not logged as one.
 */
public class ClientGoneException extends IOException {

    private static final long serialVersionUID = 1L;

    public ClientGoneException(IOException cause) {
        super(cause.getMessage(), cause);
    }

    /** Is it, or one that a writer has wrapped into another exception? */
    public static boolean isIn(Throwable failure) {
        for (Throwable t = failure; t != null; t = t.getCause()) {
            if (t instanceof ClientGoneException) {
                return true;
            }
        }
        return false;
    }

}

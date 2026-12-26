package fi.nls.hakunapi.records;

/** A {@link RecordSource} may throw this too: the message is told to the client, with a status of 400 */
public class BadRequestException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public BadRequestException(String message) {
        super(message);
    }

}

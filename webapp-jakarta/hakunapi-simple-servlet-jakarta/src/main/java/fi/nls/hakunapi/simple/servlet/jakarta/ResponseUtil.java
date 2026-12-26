package fi.nls.hakunapi.simple.servlet.jakarta;

import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;

import fi.nls.hakunapi.core.schemas.FeaturesException;
import fi.nls.hakunapi.core.service.FailureKind;

public class ResponseUtil {

    private static final int RETRY_AFTER_SECONDS = 5;

    public static Response exception(Status status, String message) {
        return Response
                .status(status)
                .entity(new FeaturesException(status.getStatusCode(), message))
                .type(MediaType.APPLICATION_JSON)
                .build();
    }

    /**
     * The answer to a failure of ours: 504 when a query ran out of time, 503 when trying again may help, otherwise 500.
     * The reason is for the log, it may have a file's address or a piece of SQL.
     */
    public static Response failure(Throwable failure) {
        return switch (FailureKind.of(failure)) {
        case TIMEOUT -> exception(Status.GATEWAY_TIMEOUT, "The query took too long");
        case OVERLOADED -> Response.fromResponse(exception(Status.SERVICE_UNAVAILABLE, "The service is overloaded, try again later"))
                .header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS)
                .build();
        case UNEXPECTED -> exception(Status.INTERNAL_SERVER_ERROR, "Unexpected error occured");
        };
    }

}

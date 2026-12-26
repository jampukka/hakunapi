package fi.nls.hakunapi.core.service;

import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.sql.SQLTransientException;

/** What a failure of ours is to a client */
public enum FailureKind {

    /** A query ran out of time */
    TIMEOUT,
    /** Trying again may help */
    OVERLOADED,
    UNEXPECTED;

    // PostgreSQL's driver has no exception types for these, only the SQLSTATE
    private static final String QUERY_CANCELED = "57014"; // statement_timeout
    private static final String INSUFFICIENT_RESOURCES = "53"; // class
    private static final String CANNOT_CONNECT_NOW = "57P03";

    public static FailureKind of(Throwable failure) {
        for (Throwable t = failure; t != null; t = t.getCause()) {
            String sqlState = t instanceof SQLException e && e.getSQLState() != null ? e.getSQLState() : "";
            if (t instanceof SQLTimeoutException || QUERY_CANCELED.equals(sqlState)) {
                return TIMEOUT;
            }
            if (t instanceof SQLTransientException || sqlState.startsWith(INSUFFICIENT_RESOURCES)
                    || CANNOT_CONNECT_NOW.equals(sqlState)) {
                return OVERLOADED;
            }
        }
        return UNEXPECTED;
    }

}

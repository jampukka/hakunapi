package fi.nls.hakunapi.encoding.zstd;

import java.util.List;
import java.util.Locale;

/** Reads Accept-Encoding with its weights (RFC 9110, 12.5.3) */
public final class AcceptEncoding {

    static final String ZSTD = "zstd";
    static final String GZIP = "gzip";

    private AcceptEncoding() {
        // Static methods only
    }

    /**
     * The encoding with the greatest weight, of equal ones zstd before gzip before none.
     * {@code *} is taken for gzip: a client that names no encoding hardly means one as new as zstd.
     *
     * @param acceptEncoding the values of the request's Accept-Encoding headers, may be null
     * @param zstd           whether zstd is on offer
     * @return {@code zstd}, {@code gzip} or null for none
     */
    public static String choose(List<String> acceptEncoding, boolean zstd) {
        if (acceptEncoding == null) {
            return null;
        }
        // -1: not mentioned
        double qZstd = -1;
        double qGzip = -1;
        double qIdentity = -1;
        double qAny = -1;
        for (String header : acceptEncoding) {
            if (header == null) {
                continue;
            }
            for (String token : header.split(",")) {
                int semicolon = token.indexOf(';');
                String coding = (semicolon < 0 ? token : token.substring(0, semicolon)).strip().toLowerCase(Locale.ROOT);
                double q = semicolon < 0 ? 1 : weight(token.substring(semicolon + 1));
                switch (coding) {
                case ZSTD -> qZstd = Math.max(qZstd, q);
                case GZIP, "x-gzip" -> qGzip = Math.max(qGzip, q);
                case "identity" -> qIdentity = Math.max(qIdentity, q);
                case "*" -> qAny = Math.max(qAny, q);
                default -> { }
                }
            }
        }
        if (qGzip < 0) {
            qGzip = qAny;
        }
        if (zstd && qZstd > 0 && qZstd >= qGzip && qZstd >= qIdentity) {
            return ZSTD;
        }
        return qGzip > 0 && qGzip >= qIdentity ? GZIP : null;
    }

    /** Of the parameters after a coding. One that cannot be read refuses the coding: uncompressed is always readable. */
    private static double weight(String parameters) {
        for (String parameter : parameters.split(";")) {
            String p = parameter.strip();
            if (p.regionMatches(true, 0, "q=", 0, 2)) {
                try {
                    double q = Double.parseDouble(p.substring(2).strip());
                    return q >= 0 && q <= 1 ? q : 0;
                } catch (NumberFormatException e) {
                    return 0;
                }
            }
        }
        return 1;
    }

}

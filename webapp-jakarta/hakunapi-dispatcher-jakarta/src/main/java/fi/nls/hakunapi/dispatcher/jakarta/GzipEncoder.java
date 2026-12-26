package fi.nls.hakunapi.dispatcher.jakarta;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Enumeration;
import java.util.zip.Deflater;

import jakarta.servlet.http.HttpServletRequest;

import fi.nls.hakunapi.core.util.GzipOutputStream;

public class GzipEncoder implements ResponseEncoder {

    public static final int DEFAULT_LEVEL = 5;

    private static final String GZIP = "gzip";

    private final int level;

    public GzipEncoder() {
        this(DEFAULT_LEVEL);
    }

    /** @param level 1 (fastest) - 9 (smallest) */
    public GzipEncoder(int level) throws IllegalArgumentException {
        if (level < 1 || level > 9) {
            throw new IllegalArgumentException("gzip level must be 1-9, was " + level);
        }
        this.level = level;
    }

    @Override
    public String choose(HttpServletRequest request) {
        Enumeration<String> values = request.getHeaders("Accept-Encoding");
        while (values != null && values.hasMoreElements()) {
            if (contains(values.nextElement(), GZIP)) {
                return GZIP;
            }
        }
        return null;
    }

    /** Case does not matter */
    static boolean contains(String s, String part) {
        for (int i = 0, last = s.length() - part.length(); i <= last; i++) {
            if (s.regionMatches(true, i, part, 0, part.length())) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean isStoredVarying() {
        return false;
    }

    @Override
    public Encoded open(String coding, OutputStream out, Runnable encoded) throws IOException {
        encoded.run();
        return open(out, level);
    }

    /** For an encoder that has gzip as its second choice */
    public static Encoded open(OutputStream out, int level) throws IOException {
        return new Gzip(out, new Deflater(level, true));
    }

    private static class Gzip extends Encoded {

        private final Deflater deflater;
        private final GzipOutputStream gzip;

        private Gzip(OutputStream out, Deflater deflater) throws IOException {
            this.deflater = deflater;
            this.gzip = new GzipOutputStream(out, deflater, 8192);
        }

        @Override
        public void write(int b) throws IOException {
            gzip.write(b);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            gzip.write(b, off, len);
        }

        @Override
        public void flush() throws IOException {
            gzip.flush();
        }

        @Override
        public void finish() throws IOException {
            try {
                gzip.finish();
            } finally {
                deflater.end();
            }
        }

        @Override
        public void abandon(boolean committed) {
            // Without its trailer it is not whole
            deflater.end();
        }

    }

}

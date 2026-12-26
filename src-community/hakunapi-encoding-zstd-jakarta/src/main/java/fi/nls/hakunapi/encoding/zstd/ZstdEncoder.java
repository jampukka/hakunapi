package fi.nls.hakunapi.encoding.zstd;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Collections;
import java.util.Enumeration;

import jakarta.servlet.http.HttpServletRequest;

import fi.nls.hakunapi.dispatcher.jakarta.GzipEncoder;
import fi.nls.hakunapi.dispatcher.jakarta.ResponseEncoder;

/** As {@link ZstdFeature}, for a service without JAX-RS: zstd for the clients that read it, gzip for the others */
public class ZstdEncoder implements ResponseEncoder {

    private final Zstd zstd;
    private final int gzipLevel;

    /** @param zstd from {@link Zstd#load}; null, when there is no library, leaves gzip */
    public ZstdEncoder(Zstd zstd) {
        this(zstd, GzipEncoder.DEFAULT_LEVEL);
    }

    public ZstdEncoder(Zstd zstd, int gzipLevel) {
        this.zstd = zstd;
        this.gzipLevel = gzipLevel;
    }

    @Override
    public String choose(HttpServletRequest request) {
        Enumeration<String> values = request.getHeaders("Accept-Encoding");
        return values == null || !values.hasMoreElements() ? null : AcceptEncoding.choose(Collections.list(values), zstd != null);
    }

    @Override
    public boolean isStoredVarying() {
        return true;
    }

    @Override
    public Encoded open(String coding, OutputStream out, Runnable encoded) throws IOException {
        if (AcceptEncoding.ZSTD.equals(coding)) {
            return new ZstdEncoded(zstd.compress(out, () -> { }, encoded));
        }
        encoded.run();
        return GzipEncoder.open(out, gzipLevel);
    }

    private static class ZstdEncoded extends Encoded {

        private final ZstdOutputStream out;

        private ZstdEncoded(ZstdOutputStream out) {
            this.out = out;
        }

        @Override
        public void write(int b) throws IOException {
            out.write(b);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            out.write(b, off, len);
        }

        @Override
        public void flush() throws IOException {
            out.flush();
        }

        @Override
        public void finish() throws IOException {
            out.finish();
        }

        @Override
        public void abandon(boolean committed) {
            try {
                if (committed) {
                    out.reject(0);
                }
            } finally {
                out.abort();
            }
        }

    }

}

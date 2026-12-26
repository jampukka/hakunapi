package fi.nls.hakunapi.dispatcher.jakarta;

import java.io.IOException;
import java.io.OutputStream;

import jakarta.servlet.http.HttpServletRequest;

/** Compresses responses, see {@link GzipEncoder} */
public interface ResponseEncoder {

    /** @return a content coding that the client accepts, null for none */
    public String choose(HttpServletRequest request);

    /** Whether a tile that is stored compressed has Vary: Accept-Encoding. It is decompressed for a client without gzip. */
    public boolean isStoredVarying();

    /**
     * @param coding one that {@link #choose} has given
     * @param encoded to be run before the first encoded byte is written to out. Never run when the response turns out not
     *        to be worth it and is written as it is
     */
    public Encoded open(String coding, OutputStream out, Runnable encoded) throws IOException;

    /** One response. Neither of its ends closes the stream below. */
    public abstract static class Encoded extends OutputStream {

        /** Everything has been written */
        public abstract void finish() throws IOException;

        /**
         * There will be no more, and what there is must not look whole. Frees what the encoding holds.
         *
         * @param committed false when nothing has been sent, and the response is replaced by an error
         */
        public abstract void abandon(boolean committed);

    }

}

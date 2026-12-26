package fi.nls.hakunapi.encoding.zstd;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.GZIPInputStream;

import org.junit.Before;
import org.junit.Test;

import fi.nls.hakunapi.dispatcher.jakarta.ResponseEncoder;

public class ZstdEncoderTest {

    private Zstd zstd;
    private boolean encoded;

    @Before
    public void load() {
        zstd = ZstdTestLibrary.loadOrSkip(new ZstdSettings(null, 1, 17, 1024, 2));
    }

    @Test
    public void testEncodesWhatIsLongEnough() throws IOException {
        byte[] large = new byte[100_000];
        assertArrayEquals(large, ZstdTestLibrary.decode(encode("zstd", large)));
        assertTrue(encoded);

        encoded = false;
        byte[] small = { 1, 2, 3 };
        assertArrayEquals(small, encode("zstd", small));
        assertFalse(encoded);

        byte[] gzip = encode("gzip", large);
        assertTrue(encoded);
        assertArrayEquals(large, new GZIPInputStream(new ByteArrayInputStream(gzip)).readAllBytes());
        assertEquals(0, zstd.inUse());
    }

    @Test
    public void testAbandonedIsNotWhole() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ResponseEncoder.Encoded stream = new ZstdEncoder(zstd).open("zstd", out, () -> encoded = true);
        stream.write(new byte[100_000]);
        stream.flush();
        int sent = out.size();
        stream.abandon(true);
        // A block of the reserved type, that no decoder takes
        assertTrue(out.size() > sent);
        assertEquals(0, zstd.inUse());
    }

    private byte[] encode(String coding, byte[] data) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ResponseEncoder.Encoded stream = new ZstdEncoder(zstd).open(coding, out, () -> encoded = true);
        stream.write(data);
        stream.finish();
        return out.toByteArray();
    }

}

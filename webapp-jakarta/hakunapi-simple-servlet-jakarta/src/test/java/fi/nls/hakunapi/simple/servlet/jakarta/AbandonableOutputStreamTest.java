package fi.nls.hakunapi.simple.servlet.jakarta;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.OutputStream;

import org.junit.Test;

public class AbandonableOutputStreamTest {

    @Test
    public void testFailureToWriteIsToldFromFailureToRead() {
        IOException reset = new IOException("Connection reset by peer");
        AbandonableOutputStream out = new AbandonableOutputStream(new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw reset;
            }
        });
        IOException gone = assertThrows(IOException.class, () -> out.write(new byte[1], 0, 1));
        assertSame(reset, gone.getCause());
        assertTrue(ClientGoneException.isIn(gone));
        assertTrue(ClientGoneException.isIn(new RuntimeException(gone)));
        assertFalse(ClientGoneException.isIn(new RuntimeException(reset)));
    }

}

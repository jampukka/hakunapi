package fi.nls.hakunapi.simple.webapp.jakarta.dispatcher;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Records what the dispatcher writes: status, headers and body. Only the
 * methods the dispatcher calls are implemented. Reads back through the
 * accessors, the proxy is what the servlet is given.
 */
public class FakeHttpServletResponse implements InvocationHandler {

    private static final int BUFFER_SIZE = 8192;

    private final HttpServletResponse proxy;
    private final ByteArrayOutputStream body = new ByteArrayOutputStream();
    private final ServletOutputStream out = new ServletOutputStream() {
        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void setWriteListener(WriteListener listener) {
            // Writes are synchronous, nothing to notify
        }

        @Override
        public void write(int b) {
            body.write(b);
        }

        @Override
        public void write(byte[] b, int off, int len) {
            body.write(b, off, len);
        }
    };
    private final Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private int status = 200;
    private boolean flushed;

    public FakeHttpServletResponse() {
        this.proxy = (HttpServletResponse) Proxy.newProxyInstance(HttpServletResponse.class.getClassLoader(),
                new Class<?>[] { HttpServletResponse.class }, this);
    }

    public HttpServletResponse proxy() {
        return proxy;
    }

    public int getStatus() {
        return status;
    }

    /**
     * Case-insensitive names, each as first set; values in the order added.
     */
    public Map<String, List<String>> getHeaders() {
        return headers;
    }

    public byte[] getBody() {
        return body.toByteArray();
    }

    /**
     * As a container at the end of the request: an uncommitted response
     * without Content-Length gets the length of what was buffered.
     */
    public void complete() {
        if (!isCommitted() && !headers.containsKey("Content-Length")) {
            set("Content-Length", String.valueOf(body.size()));
        }
    }

    @Override
    public Object invoke(Object proxy, Method m, Object[] args) {
        switch (m.getName()) {
        case "setStatus": status = (Integer) args[0]; return null;
        case "getStatus": return status;
        case "setHeader": set((String) args[0], (String) args[1]); return null;
        case "addHeader":
            headers.computeIfAbsent((String) args[0], __ -> new ArrayList<>()).add((String) args[1]);
            return null;
        case "getHeader": {
            List<String> values = headers.get((String) args[0]);
            return values == null ? null : values.get(0);
        }
        case "getHeaders": return headers.getOrDefault((String) args[0], List.of());
        case "getHeaderNames": return List.copyOf(headers.keySet());
        case "containsHeader": return headers.containsKey((String) args[0]);
        case "setContentType": set("Content-Type", (String) args[0]); return null;
        case "setCharacterEncoding": return null;
        case "setBufferSize": return null;
        case "getBufferSize": return BUFFER_SIZE;
        case "setContentLength": set("Content-Length", String.valueOf(args[0])); return null;
        case "setContentLengthLong": set("Content-Length", String.valueOf(args[0])); return null;
        // The container's error page is not modelled: an empty body, as the in-memory Jersey container sends
        case "sendError": status = (Integer) args[0]; body.reset(); return null;
        case "getOutputStream": return out;
        case "flushBuffer": flushed = true; return null;
        case "isCommitted": return isCommitted();
        case "reset":
            if (isCommitted()) {
                throw new IllegalStateException("Response already committed");
            }
            status = 200;
            headers.clear();
            body.reset();
            return null;
        default: throw new UnsupportedOperationException(m.getName());
        }
    }

    private void set(String name, String value) {
        List<String> values = new ArrayList<>();
        values.add(value);
        headers.put(name, values);
    }

    private boolean isCommitted() {
        return flushed || body.size() > BUFFER_SIZE;
    }

}

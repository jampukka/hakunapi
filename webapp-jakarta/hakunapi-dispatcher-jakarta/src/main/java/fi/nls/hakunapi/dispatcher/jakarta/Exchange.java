package fi.nls.hakunapi.dispatcher.jakarta;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.GZIPInputStream;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import fi.nls.hakunapi.core.service.ClientGoneException;
import fi.nls.hakunapi.core.service.ServiceRequest;

/**
 * A request and its response. Everything is read from the request when it is first asked for: a tile needs hardly any
 * of it.
 */
public class Exchange {

    private static final String ACCEPT = "Accept";
    private static final String VARY = "Vary";
    private static final String ACCEPT_ENCODING = "Accept-Encoding";
    private static final String CONTENT_ENCODING = "Content-Encoding";
    private static final String GZIP = "gzip";

    private final Dispatcher dispatcher;
    private final HttpServletRequest request;
    private final HttpServletResponse response;
    private final boolean head;

    // The path that is routed, and where its segments begin and end
    private String path;
    private int[] bounds;
    private int segments;
    private Route route;

    private Map<String, List<String>> queryParams;
    private List<String> accept;
    private boolean acceptRead;

    /** What the servlet filters in front have set, which stays on an error that replaces the response */
    private final Map<String, List<String>> outerHeaders;

    private boolean filtered;
    /** Request headers the response depends on, null for none */
    private List<String> vary;
    private boolean lengthSet;
    private OutputStream body;
    private ResponseEncoder.Encoded encoded;
    private Counter counter;

    Exchange(Dispatcher dispatcher, HttpServletRequest request, HttpServletResponse response) {
        this.dispatcher = dispatcher;
        this.request = request;
        this.response = response;
        this.head = "HEAD".equals(request.getMethod());
        this.outerHeaders = getHeadersSet(response);
    }

    private static Map<String, List<String>> getHeadersSet(HttpServletResponse response) {
        Collection<String> names = response.getHeaderNames();
        if (names.isEmpty()) {
            return Map.of();
        }
        Map<String, List<String>> headers = new HashMap<>();
        for (String name : names) {
            headers.put(name, List.copyOf(response.getHeaders(name)));
        }
        return headers;
    }

    public HttpServletRequest getRequest() {
        return request;
    }

    public HttpServletResponse getResponse() {
        return response;
    }

    public boolean isHead() {
        return head;
    }

    // ---- request ----

    void route(Router router) {
        String uri = request.getRequestURI();
        int from = getBase(uri);
        if (uri.indexOf('%', from) < 0 && uri.indexOf(';', from) < 0) {
            path = uri;
            bounds = new int[16];
            int end = uri.length();
            // One slash at the end makes no difference
            if (end > from + 1 && uri.charAt(end - 1) == '/') {
                end--;
            }
            int start = from < end && uri.charAt(from) == '/' ? from + 1 : from;
            while (start < end || start == end && segments > 0 && uri.charAt(start - 1) == '/') {
                int slash = uri.indexOf('/', start);
                int to = slash < 0 || slash > end ? end : slash;
                addSegment(start, to);
                if (to == end) {
                    break;
                }
                start = to + 1;
            }
        } else {
            StringBuilder decoded = new StringBuilder(uri.length());
            String[] parts = uri.substring(from).split("/", -1);
            bounds = new int[2 * parts.length];
            int last = parts.length > 1 && parts[parts.length - 1].isEmpty() ? parts.length - 1 : parts.length;
            for (int i = parts[0].isEmpty() ? 1 : 0; i < last; i++) {
                int semicolon = parts[i].indexOf(';');
                int start = decoded.length();
                decoded.append(UriDecoder.decode(semicolon < 0 ? parts[i] : parts[i].substring(0, semicolon), false));
                addSegment(start, decoded.length());
            }
            path = decoded.toString();
            // The root with parameters: /;jsessionid=1
            if (segments == 1 && bounds[0] == bounds[1]) {
                segments = 0;
            }
        }
        route = router.match(path, bounds, segments);
    }

    private void addSegment(int from, int to) {
        if (2 * segments == bounds.length) {
            bounds = Arrays.copyOf(bounds, 2 * bounds.length);
        }
        bounds[2 * segments] = from;
        bounds[2 * segments + 1] = to;
        segments++;
    }

    /** Where the path below the servlet's mapping begins */
    private int getBase(String uri) {
        int base = request.getContextPath().length();
        String servletPath = request.getServletPath();
        if ((request.getPathInfo() != null || isMappingItself(servletPath)) && uri.startsWith(servletPath, base)) {
            base += servletPath.length();
        }
        return base;
    }

    /**
     * There is no path info either when the servlet is mapped to / or to one path only, and the servlet path is all of the path,
     * or when it is mapped to /x/* and /x is asked for. A filter may have changed the path but not the mapping, so the two are
     * compared.
     */
    private boolean isMappingItself(String servletPath) {
        String pattern = request.getHttpServletMapping().getPattern();
        return pattern.length() == servletPath.length() + 2 && pattern.startsWith(servletPath) && pattern.endsWith("/*");
    }

    /** null if there is no such path */
    Route getRoute() {
        return route;
    }

    /** Decoded value of the {name} segment of the route's path */
    public String getPathParam(String name) {
        int i = route.indexOf(name);
        return path.substring(bounds[2 * i], bounds[2 * i + 1]);
    }

    public long getPathLong(String name) throws NumberFormatException {
        int i = route.indexOf(name);
        return Long.parseLong(path, bounds[2 * i], bounds[2 * i + 1], 10);
    }

    /** The decoded path below the servlet's, without a slash at the beginning */
    public String getPath() {
        String uri = request.getRequestURI();
        int from = getBase(uri);
        String encoded = from < uri.length() && uri.charAt(from) == '/' ? uri.substring(from + 1) : uri.substring(from);
        return UriDecoder.decode(encoded, false);
    }

    public Map<String, List<String>> getQueryParams() {
        if (queryParams == null) {
            queryParams = UriDecoder.parseQuery(request.getQueryString());
        }
        return queryParams;
    }

    /** The first value, null if there is none */
    public String getQueryParam(String name) {
        if (queryParams == null && request.getQueryString() == null) {
            return null;
        }
        List<String> values = getQueryParams().get(name);
        return values == null ? null : values.get(0);
    }

    /** All values of a request header, comma separated, null if it is missing. Accept is as {@link #getAccept}. */
    public String getHeader(String name) {
        if (ACCEPT.equalsIgnoreCase(name)) {
            List<String> values = getAccept();
            return values == null ? null : String.join(",", values);
        }
        Enumeration<String> values = request.getHeaders(name);
        if (values == null || !values.hasMoreElements()) {
            return null;
        }
        String first = values.nextElement();
        if (!values.hasMoreElements()) {
            return first;
        }
        StringBuilder sb = new StringBuilder(first);
        while (values.hasMoreElements()) {
            sb.append(',').append(values.nextElement());
        }
        return sb.toString();
    }

    /** Values of the Accept header, where the f parameter has been taken into account. null if there is none. */
    public List<String> getAccept() {
        if (!acceptRead) {
            // An f that there is has been read by applyFormat
            readAccept(null);
        }
        return accept;
    }

    public void setAccept(List<String> accept) {
        this.accept = accept;
        this.acceptRead = true;
    }

    /** @throws IllegalArgumentException if the f parameter names no format */
    void applyFormat() throws IllegalArgumentException {
        String f = getQueryParam(AcceptRewrite.F_QUERY_PARAM);
        if (f != null && !f.isBlank()) {
            readAccept(f);
        }
    }

    private void readAccept(String f) {
        Enumeration<String> values = request.getHeaders(ACCEPT);
        accept = values == null || !values.hasMoreElements() ? null : Collections.list(values);
        List<String> rewritten = dispatcher.getAcceptRewrite().rewrite(f, accept == null ? null : accept.get(0));
        if (rewritten != null) {
            accept = rewritten;
        }
        acceptRead = true;
    }

    /** What the services read of a request */
    public ServiceRequest getServiceRequest() {
        return new ServiceRequest(getPath(), getQueryParams(), () -> Negotiation.acceptLanguages(getHeader("Accept-Language")),
                request.getUserPrincipal(), getHeaders(), this::getHeader);
    }

    private Map<String, String> getHeaders() {
        Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Enumeration<String> names = request.getHeaderNames();
        while (names.hasMoreElements()) {
            String name = names.nextElement();
            headers.put(name, request.getHeader(name));
        }
        List<String> values = getAccept();
        if (values != null) {
            headers.put(ACCEPT, values.get(0));
        }
        return headers;
    }

    /**
     * The media type of a resource that the client prefers.
     *
     * @return null if it accepts none of them
     */
    public String select(List<String> produces) {
        varyBy(ACCEPT);
        if (!dispatcher.getService().getLanguages().isEmpty()) {
            // Texts, the page of an error, and links that carry the language along
            varyBy("Accept-Language");
        }
        return Negotiation.select(getAccept(), produces);
    }

    // ---- response ----

    public void setHeader(String name, String value) {
        response.setHeader(name, value);
    }

    public void addHeader(String name, String value) {
        response.addHeader(name, value);
    }

    /** The response depends on this request header, also if it turns out to be an error or a 304: Vary has it, once */
    public void varyBy(String header) {
        if (filtered) {
            addVary(header);
            return;
        }
        if (vary == null) {
            vary = new ArrayList<>(3);
        }
        vary.add(header);
    }

    /** As the entity would, for a response that has none (304) */
    public void varyByEncoding() {
        if (dispatcher.getEncoder() != null) {
            varyBy(ACCEPT_ENCODING);
        }
    }

    /** As {@link #varyByEncoding} for what {@link #beginEncoded} would write */
    public void varyByStoredEncoding() {
        ResponseEncoder encoder = dispatcher.getEncoder();
        if (encoder != null && encoder.isStoredVarying()) {
            varyBy(ACCEPT_ENCODING);
        }
    }

    private void addVary(String header) {
        for (String value : response.getHeaders(VARY)) {
            for (String name : value.split(",")) {
                if (header.equalsIgnoreCase(name.strip())) {
                    return;
                }
            }
        }
        response.addHeader(VARY, header);
    }

    /** Tells the filters what is about to be written. Once, the methods below do it if it has not been done. */
    Object filter(Object entity) throws Exception {
        if (!filtered) {
            filtered = true;
            if (vary != null) {
                vary.forEach(this::addVary);
            }
            for (ExchangeFilter filter : dispatcher.getFilters()) {
                entity = filter.response(this, entity);
            }
        }
        return entity;
    }

    /** A response without an entity. Headers come before this. */
    public void begin(int status) throws Exception {
        filter(null);
        response.setStatus(status);
    }

    /**
     * A response with an entity, compressed when the client takes it. Headers come before this.
     *
     * @return the stream to write the entity to. It is not to be closed.
     */
    public OutputStream begin(int status, String contentType) throws Exception {
        filter(null);
        response.setStatus(status);
        response.setContentType(contentType);
        OutputStream out = openBody();
        ResponseEncoder encoder = dispatcher.getEncoder();
        if (encoder == null || lengthSet || isCompressedImage(contentType) || response.containsHeader(CONTENT_ENCODING)) {
            return out;
        }
        // Also when not compressed: a shared cache must not give this to a client that asks otherwise
        varyByEncoding();
        String coding = encoder.choose(request);
        if (coding != null) {
            encoded = encoder.open(coding, out, () -> response.setHeader(CONTENT_ENCODING, coding));
            body = encoded;
        }
        return body;
    }

    /** As {@link #begin(int, String)} for bytes, which are not compressed: tiles that are stored, mostly images */
    public void write(int status, String contentType, byte[] bytes) throws Exception {
        setContentLength(bytes.length);
        begin(status, contentType).write(bytes);
    }

    /** As {@link #beginEncoded} for bytes */
    public void writeEncoded(int status, String contentType, byte[] bytes, String contentEncoding) throws Exception {
        beginEncoded(status, contentType, contentEncoding, bytes.length).write(bytes);
    }

    /**
     * As {@link #begin(int, String)} for what is compressed already. A client without gzip gets it decompressed.
     *
     * @return the stream to write the compressed entity to
     */
    public OutputStream beginEncoded(int status, String contentType, String contentEncoding) throws Exception {
        return beginEncoded(status, contentType, contentEncoding, -1);
    }

    private OutputStream beginEncoded(int status, String contentType, String contentEncoding, int length) throws Exception {
        varyByStoredEncoding();
        ResponseEncoder encoder = dispatcher.getEncoder();
        boolean decompress = encoder != null && GZIP.equals(contentEncoding)
                && !Negotiation.acceptsGzip(request.getHeaders(ACCEPT_ENCODING));
        if (!decompress) {
            response.setHeader(CONTENT_ENCODING, contentEncoding);
            if (length >= 0) {
                setContentLength(length);
            }
        }
        filter(null);
        response.setStatus(status);
        response.setContentType(contentType);
        OutputStream out = openBody();
        if (decompress) {
            encoded = new Gunzip(out);
            body = encoded;
        }
        return body;
    }

    public void setContentLength(int length) {
        response.setContentLength(length);
        lengthSet = true;
    }

    // Images are compressed already (PNG, JPEG, WebP); SVG is text
    private static boolean isCompressedImage(String contentType) {
        return contentType.regionMatches(true, 0, "image/", 0, 6) && !contentType.regionMatches(true, 6, "svg+xml", 0, 7);
    }

    private OutputStream openBody() throws IOException {
        if (head) {
            body = counter = new Counter();
        } else {
            body = new Body(response);
        }
        return body;
    }

    /** Has something been written that the client may have seen? */
    boolean isCommitted() {
        return response.isCommitted();
    }

    /** Everything has been written */
    void finish() throws IOException {
        if (encoded != null) {
            encoded.finish();
            encoded = null;
        }
        // The length of the entity a GET would have, when it is one that is told for a GET
        if (counter != null && !lengthSet && counter.count <= dispatcher.getBufferSize()) {
            response.setContentLengthLong(counter.count);
        }
    }

    /** What was begun is not finished */
    void abandon() {
        if (encoded != null) {
            encoded.abandon(isCommitted());
            encoded = null;
        }
    }

    /** Nothing has been sent, and an error is about to be answered in place of what was begun */
    void reset() {
        abandon();
        response.reset();
        outerHeaders.forEach((name, values) -> values.forEach(value -> response.addHeader(name, value)));
        body = null;
        counter = null;
        lengthSet = false;
        filtered = false;
    }

    /** Holds what is written until all of it is there to be decompressed */
    private static class Gunzip extends ResponseEncoder.Encoded {

        private final OutputStream out;
        private final ByteArrayOutputStream compressed = new ByteArrayOutputStream(16 * 1024);

        private Gunzip(OutputStream out) {
            this.out = out;
        }

        @Override
        public void write(int b) {
            compressed.write(b);
        }

        @Override
        public void write(byte[] b, int off, int len) {
            compressed.write(b, off, len);
        }

        @Override
        public void finish() throws IOException {
            try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(compressed.toByteArray()))) {
                in.transferTo(out);
            }
        }

        @Override
        public void abandon(boolean committed) {
            // NOP
        }

    }

    /** Writers flush at their end, and a response that is flushed can no longer have a Content-Length or be replaced by an error */
    private static class Body extends OutputStream {

        private final HttpServletResponse response;
        private final OutputStream out;

        private Body(HttpServletResponse response) throws IOException {
            this.response = response;
            this.out = response.getOutputStream();
        }

        @Override
        public void write(int b) throws IOException {
            try {
                out.write(b);
            } catch (IOException e) {
                throw new ClientGoneException(e);
            }
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            try {
                out.write(b, off, len);
            } catch (IOException e) {
                throw new ClientGoneException(e);
            }
        }

        @Override
        public void flush() throws IOException {
            if (response.isCommitted()) {
                try {
                    out.flush();
                } catch (IOException e) {
                    throw new ClientGoneException(e);
                }
            }
        }

    }

    private static class Counter extends OutputStream {

        private long count;

        @Override
        public void write(int b) {
            count++;
        }

        @Override
        public void write(byte[] b, int off, int len) {
            count += len;
        }

    }

}

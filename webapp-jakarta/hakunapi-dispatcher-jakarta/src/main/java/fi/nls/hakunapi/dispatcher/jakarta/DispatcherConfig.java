package fi.nls.hakunapi.dispatcher.jakarta;

import java.util.ArrayList;
import java.util.List;

import fi.nls.hakunapi.core.FeatureServiceConfig;

/** What a {@link DispatcherServlet} serves and how. Read when the servlet is made, changes after that have no effect. */
public class DispatcherConfig {

    /** A response that fits is sent with a Content-Length, and is replaced by an error if it fails */
    public static final int DEFAULT_BUFFER_SIZE = 8192;

    private final FeatureServiceConfig service;
    private final List<ExchangeFilter> filters = new ArrayList<>();
    private ResponseEncoder encoder = new GzipEncoder();
    private int bufferSize = DEFAULT_BUFFER_SIZE;

    /** @param service that has its API extensions already: they are asked for their routes */
    public DispatcherConfig(FeatureServiceConfig service) {
        this.service = service;
    }

    public FeatureServiceConfig getService() {
        return service;
    }

    public List<ExchangeFilter> getFilters() {
        return filters;
    }

    public DispatcherConfig addFilter(ExchangeFilter filter) {
        filters.add(filter);
        return this;
    }

    public ResponseEncoder getEncoder() {
        return encoder;
    }

    /** @param encoder null to compress nothing */
    public DispatcherConfig setEncoder(ResponseEncoder encoder) {
        this.encoder = encoder;
        return this;
    }

    public int getBufferSize() {
        return bufferSize;
    }

    public DispatcherConfig setBufferSize(int bufferSize) {
        this.bufferSize = bufferSize;
        return this;
    }

}

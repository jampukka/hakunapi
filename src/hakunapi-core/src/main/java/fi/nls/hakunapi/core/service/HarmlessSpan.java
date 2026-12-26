package fi.nls.hakunapi.core.service;

import java.util.function.Consumer;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.core.request.WriteReport;
import fi.nls.hakunapi.core.telemetry.TelemetrySpan;

/** A span whose failures are logged and do not reach the response it is about */
class HarmlessSpan implements TelemetrySpan {

    private static final Logger LOG = LoggerFactory.getLogger(HarmlessSpan.class);

    private final TelemetrySpan span;

    HarmlessSpan(Supplier<TelemetrySpan> spans) {
        TelemetrySpan opened = TelemetrySpan.NOP;
        try {
            opened = spans.get();
        } catch (RuntimeException e) {
            LOG.warn("Telemetry failed", e);
        }
        this.span = opened;
    }

    @Override
    public void counts(int count) {
        harmless(it -> it.counts(count));
    }

    @Override
    public void counts(WriteReport report) {
        harmless(it -> it.counts(report));
    }

    @Override
    public void put(String key, String value) {
        harmless(it -> it.put(key, value));
    }

    @Override
    public void close() {
        harmless(TelemetrySpan::close);
    }

    private void harmless(Consumer<TelemetrySpan> call) {
        try {
            call.accept(span);
        } catch (RuntimeException e) {
            LOG.warn("Telemetry failed", e);
        }
    }

}

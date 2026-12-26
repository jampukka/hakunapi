package fi.nls.hakunapi.dispatcher.jakarta;

/** The headers of the reference webapp for a script on another site, in every response */
public class Cors implements ExchangeFilter {

    @Override
    public Object response(Exchange ex, Object entity) {
        ex.setHeader("Access-Control-Allow-Origin", "*");
        ex.setHeader("Access-Control-Allow-Credentials", "true");
        ex.setHeader("Access-Control-Allow-Headers", "origin, content-type, accept, authorization");
        ex.setHeader("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS, HEAD");
        return entity;
    }

}

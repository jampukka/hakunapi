package fi.nls.hakunapi.dispatcher.jakarta;

/** Answers GET, and HEAD, whose entity is counted but not sent */
@FunctionalInterface
public interface RouteHandler {

    public void handle(Exchange ex) throws Exception;

}

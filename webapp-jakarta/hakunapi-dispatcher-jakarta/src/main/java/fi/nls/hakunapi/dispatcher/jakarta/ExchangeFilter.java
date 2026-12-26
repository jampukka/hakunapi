package fi.nls.hakunapi.dispatcher.jakarta;

/**
 * What an application adds to every request, or to some. Filters are called in the order they were added. For what does not
 * need to know of routes or entities a servlet Filter in front of the servlet does as well.
 */
public interface ExchangeFilter {

    /** The route is known, nothing has been answered: {@link Exchange#setAccept} is still in time. Not called when there is no route. */
    public default void request(Exchange ex) throws Exception {
        // NOP
    }

    /**
     * Before the status and the headers are sent, once for each response, also for an error. Headers can be added.
     *
     * @param entity what is about to be written: a document of the API (CollectionInfo, TileJSON, ...), the HTMLContext of
     *        a page, or a FeaturesException. null for features and tiles, which are written as they are read, and for a
     *        response that has no entity
     * @return entity, or another of the same class to write in its place
     */
    public default Object response(Exchange ex, Object entity) throws Exception {
        return entity;
    }

}

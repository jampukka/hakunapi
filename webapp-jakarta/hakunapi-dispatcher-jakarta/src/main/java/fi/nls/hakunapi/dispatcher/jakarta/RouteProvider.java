package fi.nls.hakunapi.dispatcher.jakarta;

import java.util.List;

/**
 * An {@link fi.nls.hakunapi.core.extension.ApiExtension} that serves paths of its own implements this too. A subclass that
 * leaves routes out needs to do nothing about the OpenAPI document: a path that has no route is not in it.
 */
public interface RouteProvider {

    /** Asked once, when the dispatcher is made */
    public List<Route> getRoutes(Dispatcher dispatcher);

}

package fi.nls.hakunapi.dispatcher.jakarta;

import java.util.List;

/**
 * A path that is served. A {name} segment of it takes any one segment of the request's path.
 */
public class Route {

    private final String path;
    private final RouteHandler handler;
    private final List<String> segments;

    public Route(String path, RouteHandler handler) {
        this.path = path;
        this.handler = handler;
        this.segments = Router.split(path);
    }

    public String getPath() {
        return path;
    }

    public RouteHandler getHandler() {
        return handler;
    }

    List<String> getSegments() {
        return segments;
    }

    /** Which segment of the path is the parameter: the same in the template and in a path that matches it. -1 if none is. */
    int indexOf(String param) {
        for (int i = 0; i < segments.size(); i++) {
            String s = segments.get(i);
            if (s.length() == param.length() + 2 && s.charAt(0) == '{' && s.startsWith(param, 1)) {
                return i;
            }
        }
        return -1;
    }

}

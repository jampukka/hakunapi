package fi.nls.hakunapi.dispatcher.jakarta;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Finds the route of a path. A segment that is written out in a route wins over a {name} in its place, in whatever order
 * the routes were added.
 */
public class Router {

    private final Node root = new Node();

    public void add(Route route) {
        Node node = root;
        for (String segment : route.getSegments()) {
            node = node.child(segment);
        }
        if (node.route != null) {
            throw new IllegalArgumentException("Two routes for " + route.getPath());
        }
        node.route = route;
    }

    /**
     * @param path that has the segments
     * @param bounds where each segment begins and ends in path
     * @param count number of segments
     * @return null if there is none
     */
    Route match(String path, int[] bounds, int count) {
        return match(root, path, bounds, count, 0);
    }

    /** Is there a route for a path, itself a template or not? */
    boolean matches(String path) {
        StringBuilder sb = new StringBuilder();
        List<String> segments = split(path);
        int[] bounds = new int[2 * segments.size()];
        for (int i = 0; i < segments.size(); i++) {
            bounds[2 * i] = sb.length();
            sb.append(segments.get(i));
            bounds[2 * i + 1] = sb.length();
        }
        return match(sb.toString(), bounds, segments.size()) != null;
    }

    private static Route match(Node node, String path, int[] bounds, int count, int i) {
        if (i == count) {
            return node.route;
        }
        int from = bounds[2 * i];
        int to = bounds[2 * i + 1];
        Node literal = node.literal(path, from, to);
        if (literal != null) {
            Route route = match(literal, path, bounds, count, i + 1);
            if (route != null) {
                return route;
            }
        }
        return node.any != null && to > from ? match(node.any, path, bounds, count, i + 1) : null;
    }

    static List<String> split(String path) {
        List<String> segments = new ArrayList<>();
        int start = path.startsWith("/") ? 1 : 0;
        while (start < path.length()) {
            int slash = path.indexOf('/', start);
            int end = slash < 0 ? path.length() : slash;
            segments.add(path.substring(start, end));
            start = end + 1;
        }
        return segments;
    }

    private static class Node {

        // Arrays rather than a map: a region of the path is compared, without making a String of it
        private String[] names = new String[0];
        private Node[] literals = new Node[0];
        private Node any;
        private Route route;

        private Node child(String segment) {
            if (segment.startsWith("{") && segment.endsWith("}")) {
                if (any == null) {
                    any = new Node();
                }
                return any;
            }
            Node child = literal(segment, 0, segment.length());
            if (child == null) {
                int n = names.length;
                names = Arrays.copyOf(names, n + 1);
                literals = Arrays.copyOf(literals, n + 1);
                names[n] = segment;
                literals[n] = child = new Node();
            }
            return child;
        }

        private Node literal(String path, int from, int to) {
            int len = to - from;
            for (int i = 0; i < names.length; i++) {
                if (names[i].length() == len && path.startsWith(names[i], from)) {
                    return literals[i];
                }
            }
            return null;
        }
    }

}

package fi.nls.hakunapi.dispatcher.jakarta;

import java.util.Enumeration;

import jakarta.servlet.http.HttpServletRequest;

/** If-Match and If-None-Match (RFC 9110, 13.1) */
public class Preconditions {

    private Preconditions() {
        // Static methods only
    }

    /**
     * @param tag of what would be answered: "..." or, a weak one, W/"..."
     * @return 304 when the client has it already, 412 when it wants another one, 0 when it is to be sent
     * @throws IllegalArgumentException if a header has something that is not a tag
     */
    public static int evaluate(HttpServletRequest request, String tag) throws IllegalArgumentException {
        Enumeration<String> ifMatch = request.getHeaders("If-Match");
        if (ifMatch != null && ifMatch.hasMoreElements()) {
            // The comparison is a strong one, which a weak tag never passes
            return matches(ifMatch, tag.startsWith("W/") ? null : tag, true) ? 0 : 412;
        }
        Enumeration<String> ifNoneMatch = request.getHeaders("If-None-Match");
        return ifNoneMatch != null && ifNoneMatch.hasMoreElements() && matches(ifNoneMatch, tag, false) ? 304 : 0;
    }

    private static boolean matches(Enumeration<String> values, String tag, boolean strong) {
        int from = tag != null && tag.startsWith("W/") ? 2 : 0;
        boolean matches = false;
        while (values.hasMoreElements()) {
            String value = values.nextElement().strip();
            if (value.equals("*")) {
                return true;
            }
            for (int i = 0; i < value.length();) {
                int start = value.startsWith("W/", i) ? i + 2 : i;
                int end = start < value.length() && value.charAt(start) == '"' ? value.indexOf('"', start + 1) : -1;
                if (end < 0) {
                    throw new IllegalArgumentException("Error parsing entity tag: " + value);
                }
                // From the quote on: a weak and a strong tag are the same here
                int length = end + 1 - start;
                matches |= tag != null && !(strong && start > i) && tag.length() == from + length && tag.regionMatches(from, value, start, length);
                i = end + 1;
                while (i < value.length() && (value.charAt(i) == ',' || value.charAt(i) == ' ' || value.charAt(i) == '\t')) {
                    i++;
                }
            }
        }
        return matches;
    }

}

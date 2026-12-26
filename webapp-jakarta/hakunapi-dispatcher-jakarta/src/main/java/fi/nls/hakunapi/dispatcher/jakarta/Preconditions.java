package fi.nls.hakunapi.dispatcher.jakarta;

import java.util.Enumeration;

import jakarta.servlet.http.HttpServletRequest;

/** If-Match and If-None-Match (RFC 9110, 13.1). One with something that is not a tag is as if it had not been sent. */
public class Preconditions {

    private Preconditions() {
        // Static methods only
    }

    /**
     * @param tag of what would be answered: "..." or, a weak one, W/"..."
     * @return 304 when the client has it already, 412 when it wants another one, 0 when it is to be sent
     */
    public static int evaluate(HttpServletRequest request, String tag) {
        // The comparison is a strong one, which a weak tag never passes
        Boolean ifMatch = matches(request.getHeaders("If-Match"), tag.startsWith("W/") ? null : tag, true);
        if (ifMatch != null) {
            return ifMatch ? 0 : 412;
        }
        return Boolean.TRUE.equals(matches(request.getHeaders("If-None-Match"), tag, false)) ? 304 : 0;
    }

    /** @return null if there is no header, or it is to be ignored */
    private static Boolean matches(Enumeration<String> values, String tag, boolean strong) {
        if (values == null || !values.hasMoreElements()) {
            return null;
        }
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
                    return null;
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

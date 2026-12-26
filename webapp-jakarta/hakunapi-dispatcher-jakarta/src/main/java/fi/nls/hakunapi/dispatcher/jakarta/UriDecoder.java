package fi.nls.hakunapi.dispatcher.jakarta;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

class UriDecoder {

    private UriDecoder() {
        // Static methods only
    }

    static Map<String, List<String>> parseQuery(String query) {
        Map<String, List<String>> params = new HashMap<>();
        if (query == null) {
            return params;
        }
        for (int from = 0; from <= query.length();) {
            int amp = query.indexOf('&', from);
            int to = amp < 0 ? query.length() : amp;
            if (to > from) {
                int eq = query.indexOf('=', from);
                boolean valued = eq >= 0 && eq < to;
                String name = decode(query.substring(from, valued ? eq : to), true);
                String value = valued ? decode(query.substring(eq + 1, to), true) : "";
                params.computeIfAbsent(name, __ -> new ArrayList<>(1)).add(value);
            }
            from = to + 1;
        }
        return params;
    }

    /**
     * An escape that is not one is left as it is: the value is then refused for what it is, by the one who knows what it
     * should have been.
     */
    static String decode(String s, boolean plusIsSpace) {
        if (s.indexOf('%') < 0 && (!plusIsSpace || s.indexOf('+') < 0)) {
            return s;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(s.length());
        for (int i = 0; i < s.length();) {
            char c = s.charAt(i);
            if (c == '%' && i + 2 < s.length() && hex(s.charAt(i + 1)) >= 0 && hex(s.charAt(i + 2)) >= 0) {
                out.write(hex(s.charAt(i + 1)) << 4 | hex(s.charAt(i + 2)));
                i += 3;
            } else if (c == '+' && plusIsSpace) {
                out.write(' ');
                i++;
            } else {
                int n = Character.charCount(s.codePointAt(i));
                out.writeBytes(s.substring(i, i + n).getBytes(StandardCharsets.UTF_8));
                i += n;
            }
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    private static int hex(char c) {
        return c < 0x80 ? Character.digit(c, 16) : -1;
    }

}

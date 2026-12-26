package fi.nls.hakunapi.dispatcher.jakarta;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Accept and Accept-Language handling, reproducing the choices Jersey makes so
 * that both HTTP layers answer a request the same way.
 */
public class Negotiation {

    // Most preferred first; List.sort is stable, so equal ranges keep the order the client sent them in
    private static final Comparator<Range> PREFERENCE = Comparator.comparingDouble((Range r) -> -r.q)
            .thenComparingInt(r -> -r.specificity);
    private static final List<Range> ANY = List.of(new Range("*", "*", 1.0, 0));
    private static final List<String> NO_LANGUAGE_PREFERENCE = List.of(Locale.ROOT.toLanguageTag());

    private static final Pattern LANGUAGE_TAG = Pattern.compile("[A-Za-z]{1,8}(-[A-Za-z0-9]{1,8})*");
    private static final Pattern PARAMETER = Pattern.compile("\\s*([^\\s=\"]+)\\s*=\\s*([^\\s=\"]+|\"[^\"]*\")\\s*");
    private static final Pattern WEIGHT = Pattern.compile("0(\\.[0-9]{0,3})?|1(\\.0{0,3})?|\\.[0-9]{1,4}");

    private Negotiation() {
        // Block init
    }

    /**
     * Jersey sorts the Accept ranges by q, then by specificity, keeping the
     * client's order for ties, and takes the first produces entry the first
     * admitting range matches. That is the same as picking, among the ranges
     * that admit something, the one with the highest q, then specificity, then
     * the earliest position - which needs no list, so the header is scanned in
     * place and nothing is allocated.
     *
     * @param accept Accept header values, null if none
     * @param produces media types the resource can produce, in order of preference
     * @return the chosen element of produces, null if none is acceptable
     */
    public static String select(List<String> accept, List<String> produces) {
        if (accept == null || accept.isEmpty()) {
            return produces.isEmpty() ? null : produces.get(0);
        }
        String best = null;
        double bestRank = -1;
        int bestSpecificity = -1;
        for (String value : accept) {
            int len = value.length();
            for (int from = 0; from <= len;) {
                int comma = value.indexOf(',', from, len);
                int to = comma < 0 ? len : comma;
                int semi = value.indexOf(';', from, to);
                int params = semi < 0 ? to : semi;
                int start = skipSpace(value, from, params);
                int end = trimSpace(value, start, params);
                if (start < end) {
                    double q = q(value, params, to);
                    // The sort puts q=NaN after every number, yet "q <= 0" does not exclude it
                    double rank = Double.isNaN(q) ? 0 : q;
                    int slash = value.indexOf('/', start, end);
                    int specificity = specificity(value, start, end, slash);
                    // Strictly better only: an equal range seen earlier wins, as in the stable sort
                    if ((q > 0 || Double.isNaN(q))
                            && (rank > bestRank || rank == bestRank && specificity > bestSpecificity)) {
                        String p = firstMatch(value, start, end, slash, produces);
                        if (p != null) {
                            best = p;
                            bestRank = rank;
                            bestSpecificity = specificity;
                        }
                    }
                }
                from = to + 1;
            }
        }
        return best;
    }

    /** Whether a page of HTML is what the client wants most */
    static boolean prefersHtml(List<String> accept) {
        List<Range> ranges = parse(accept);
        return !ranges.isEmpty() && "text".equals(ranges.get(0).type) && "html".equals(ranges.get(0).subtype);
    }

    /** Those of a media type without its weight, as Jersey writes them: ;version=1 */
    private static String parameters(String value, int from, int to) {
        if (from == to) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String param : value.substring(from + 1, to).split(";")) {
            Matcher m = PARAMETER.matcher(param);
            if (m.matches() && !m.group(1).equalsIgnoreCase("q")) {
                sb.append(';').append(m.group(1).toLowerCase(Locale.ROOT)).append('=').append(m.group(2));
            }
        }
        return sb.toString();
    }

    /**
     * Content-Type Jersey gives a response without entity whose method
     * declares no media type: the most preferred concrete Accept type.
     */
    public static String withoutEntity(List<String> accept) {
        String best = null;
        double bestQ = 0;
        if (accept != null) {
            for (String value : accept) {
                int len = value.length();
                for (int from = 0; from <= len;) {
                    int comma = value.indexOf(',', from, len);
                    int to = comma < 0 ? len : comma;
                    int semi = value.indexOf(';', from, to);
                    int params = semi < 0 ? to : semi;
                    int start = skipSpace(value, from, params);
                    int end = trimSpace(value, start, params);
                    int slash = start < end ? value.indexOf('/', start, end) : -1;
                    if (slash >= 0 && specificity(value, start, end, slash) == 2) {
                        double q = q(value, params, to);
                        if (q > bestQ) {
                            best = value.substring(start, end).toLowerCase(Locale.ROOT) + parameters(value, params, to);
                            bestQ = q;
                        }
                    }
                    from = to + 1;
                }
            }
        }
        return best == null ? "application/octet-stream" : best;
    }

    /**
     * Media type of Jersey's automatic OPTIONS response: text/plain (with the
     * allowed methods as body) when the most preferred Accept range admits
     * it, otherwise an empty response typed as that range.
     */
    public static String options(List<String> accept) {
        for (Range range : parse(accept)) {
            if (range.q <= 0) {
                continue;
            }
            if (range.matches("text/plain")) {
                return "text/plain";
            }
            return range.specificity == 2 ? range.type + "/" + range.subtype : "application/octet-stream";
        }
        return "application/octet-stream";
    }

    /**
     * Accept-Encoding allows gzip, honouring q=0, as Jersey's
     * GunzipInterceptor decides whether a stored gzip entity is sent as is.
     */
    public static boolean acceptsGzip(Enumeration<String> acceptEncoding) {
        while (acceptEncoding != null && acceptEncoding.hasMoreElements()) {
            String value = acceptEncoding.nextElement();
            if (value == null) {
                continue;
            }
            for (String token : value.split(",")) {
                String[] parts = token.split(";");
                if ("gzip".equalsIgnoreCase(parts[0].trim()) && q(parts) != 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Accept-Language tags in order of preference. No header or a wildcard is "und" (Locale.ROOT), which LangNegotiation
     * treats as no preference. So is a header that does not parse, such as en_US.
     */
    public static List<String> acceptLanguages(String header) {
        if (header == null || header.isBlank()) {
            return NO_LANGUAGE_PREFERENCE;
        }
        try {
            return parseLanguages(header);
        } catch (IllegalArgumentException e) {
            return NO_LANGUAGE_PREFERENCE;
        }
    }

    private static List<String> parseLanguages(String header) throws IllegalArgumentException {
        List<Range> ranges = new ArrayList<>();
        // Nothing after the last comma is fine, nothing between two is not
        for (String part : header.strip().split(",")) {
            String[] p = part.split(";", -1);
            String tag = p[0].strip();
            if (!"*".equals(tag) && !LANGUAGE_TAG.matcher(tag).matches()) {
                throw new IllegalArgumentException("Invalid Accept-Language");
            }
            ranges.add(new Range(tag, "", languageWeight(p), 0));
        }
        ranges.sort(PREFERENCE);
        List<String> tags = new ArrayList<>(ranges.size());
        for (Range r : ranges) {
            tags.add("*".equals(r.type) ? Locale.ROOT.toLanguageTag() : Locale.forLanguageTag(r.type).toLanguageTag());
        }
        return tags;
    }

    private static double languageWeight(String[] params) throws IllegalArgumentException {
        for (int i = 1; i < params.length; i++) {
            if (i == params.length - 1 && params[i].isBlank()) {
                break;
            }
            Matcher m = PARAMETER.matcher(params[i]);
            if (!m.matches()) {
                throw new IllegalArgumentException("Invalid Accept-Language");
            }
            if ("q".equalsIgnoreCase(m.group(1))) {
                if (!WEIGHT.matcher(m.group(2)).matches()) {
                    throw new IllegalArgumentException("Invalid Accept-Language");
                }
                return Double.parseDouble(m.group(2));
            }
        }
        return 1;
    }

    /**
     * The Accept ranges, most preferred first. Scans the header in place: only
     * the type and subtype of each range become strings.
     */
    static List<Range> parse(List<String> accept) {
        if (accept == null || accept.isEmpty()) {
            return ANY;
        }
        List<Range> ranges = new ArrayList<>(4);
        for (String value : accept) {
            int len = value.length();
            for (int from = 0; from <= len;) {
                int comma = value.indexOf(',', from);
                int to = comma < 0 ? len : comma;
                addRange(ranges, value, from, to);
                from = to + 1;
            }
        }
        if (ranges.size() > 1) {
            ranges.sort(PREFERENCE);
        }
        return ranges;
    }

    // One range of an Accept value: value[from, to) is "type/subtype;param;..."
    private static void addRange(List<Range> ranges, String value, int from, int to) {
        // Searches are bounded to the range: an unbounded one makes a long header quadratic
        int semi = value.indexOf(';', from, to);
        int params = semi < 0 ? to : semi;
        int start = skipSpace(value, from, params);
        int end = trimSpace(value, start, params);
        if (start == end) {
            return;
        }
        int slash = value.indexOf('/', start, end);
        String type = token(value, start, slash < 0 ? end : slash);
        String subtype = slash < 0 ? "*" : token(value, slash + 1, end);
        int specificity = "*".equals(type) ? 0 : "*".equals(subtype) ? 1 : 2;
        ranges.add(new Range(type, subtype, q(value, params, to), specificity));
    }

    // Lower-cased; the wildcard, the usual case, without a new String
    private static String token(String value, int from, int to) {
        if (to - from == 1 && value.charAt(from) == '*') {
            return "*";
        }
        return value.substring(from, to).toLowerCase(Locale.ROOT);
    }

    // The q parameter among value[from, to) = ";param;param", 1.0 when absent or unparseable
    private static double q(String value, int from, int to) {
        while (from < to) {
            int semi = value.indexOf(';', from + 1, to);
            int next = semi < 0 ? to : semi;
            int start = skipSpace(value, from + 1, next);
            if (next - start >= 2 && value.regionMatches(true, start, "q=", 0, 2)) {
                try {
                    return Double.parseDouble(value.substring(start + 2, next).trim());
                } catch (NumberFormatException ignore) {
                    return 1.0;
                }
            }
            from = next;
        }
        return 1.0;
    }

    private static double q(String[] params) {
        for (int i = 1; i < params.length; i++) {
            String param = params[i].trim();
            if (param.regionMatches(true, 0, "q=", 0, 2)) {
                try {
                    return Double.parseDouble(param.substring(2).trim());
                } catch (NumberFormatException ignore) {
                    return 1.0;
                }
            }
        }
        return 1.0;
    }

    // 0 for */*, 1 for type/*, 2 for a concrete type; a range without slash is type/*
    private static int specificity(String value, int start, int end, int slash) {
        int typeEnd = slash < 0 ? end : slash;
        if (typeEnd - start == 1 && value.charAt(start) == '*') {
            return 0;
        }
        if (slash < 0 || end - slash == 2 && value.charAt(slash + 1) == '*') {
            return 1;
        }
        return 2;
    }

    // The first of produces the range value[start, end) admits
    private static String firstMatch(String value, int start, int end, int slash, List<String> produces) {
        int typeEnd = slash < 0 ? end : slash;
        boolean anyType = typeEnd - start == 1 && value.charAt(start) == '*';
        boolean anySubtype = slash < 0 || end - slash == 2 && value.charAt(slash + 1) == '*';
        for (int i = 0; i < produces.size(); i++) {
            String p = produces.get(i);
            int semi = p.indexOf(';');
            int pEnd = trimSpace(p, 0, semi < 0 ? p.length() : semi);
            int pStart = skipSpace(p, 0, pEnd);
            int pSlash = p.indexOf('/', pStart, pEnd);
            if ((anyType || regionEqualsIgnoreCase(value, start, typeEnd, p, pStart, pSlash))
                    && (anySubtype || regionEqualsIgnoreCase(value, slash + 1, end, p, pSlash + 1, pEnd))) {
                return p;
            }
        }
        return null;
    }

    private static boolean regionEqualsIgnoreCase(String a, int aFrom, int aTo, String b, int bFrom, int bTo) {
        int len = aTo - aFrom;
        return len == bTo - bFrom && a.regionMatches(true, aFrom, b, bFrom, len);
    }

    // As String.trim: anything up to ' ' is whitespace
    private static int skipSpace(String s, int from, int to) {
        while (from < to && s.charAt(from) <= ' ') {
            from++;
        }
        return from;
    }

    private static int trimSpace(String s, int from, int to) {
        while (to > from && s.charAt(to - 1) <= ' ') {
            to--;
        }
        return to;
    }

    record Range(String type, String subtype, double q, int specificity) {

        // mediaType is one of ours (a produces entry), always "type/subtype[;params]"
        boolean matches(String mediaType) {
            int semi = mediaType.indexOf(';');
            int end = semi < 0 ? mediaType.length() : semi;
            int start = skipSpace(mediaType, 0, end);
            end = trimSpace(mediaType, start, end);
            int slash = mediaType.indexOf('/', start);
            return ("*".equals(type) || regionEquals(type, mediaType, start, slash))
                    && ("*".equals(subtype) || regionEquals(subtype, mediaType, slash + 1, end));
        }

        private static boolean regionEquals(String lower, String s, int from, int to) {
            return to - from == lower.length() && s.regionMatches(true, from, lower, 0, lower.length());
        }

    }

}

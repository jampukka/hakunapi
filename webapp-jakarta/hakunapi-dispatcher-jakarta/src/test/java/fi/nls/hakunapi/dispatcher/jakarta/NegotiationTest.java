package fi.nls.hakunapi.dispatcher.jakarta;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import org.junit.Test;

import fi.nls.hakunapi.dispatcher.jakarta.Negotiation.Range;

public class NegotiationTest {

    private static final String[] ACCEPT = {
            "*/*",
            "application/json",
            "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "application/geo+json, application/json;q=0.5",
            "  Text/HTML ; q=0.7 , application/JSON;charset=utf-8;q=0.9",
            "text/*;q=0.3, text/html;q=0.7, text/html;level=1, text/html;level=2;q=0.4, */*;q=0.5",
            "application/json;q=0",
            "application/json;q=abc",
            "application/json; Q=0.2",
            "text/html ;q=0.5",
            "text",
            ",application/json,,",
            ";q=0.5, application/json",
            "",
            "application/vnd.oai.openapi+json;version=3.0",
            "application/json;q=0.5;foo=bar, text/html;foo=bar;q=0.6",
            "text/html;q=NaN, application/json;q=0.1",
            "application/json;q=NaN, text/*;q=NaN",
            "application/json;q=Infinity, text/html",
            "text/html;q=0.5, application/geo+json;q=0.5, text/plain",
            "*/*;q=0.9, application/json;q=0.9",
            "*;q=0.5, text/*",
    };

    private static final List<String> PRODUCES = List.of("application/geo+json", "application/json", "text/html",
            "application/vnd.oai.openapi+json;version=3.0");

    @Test
    public void testParseMatchesSplitBasedParsing() {
        for (String accept : ACCEPT) {
            assertEquals(splitParse(List.of(accept)), Negotiation.parse(List.of(accept)));
        }
        List<String> multi = Arrays.asList(ACCEPT[2], ACCEPT[4]);
        assertEquals(splitParse(multi), Negotiation.parse(multi));
        assertEquals(splitParse(null), Negotiation.parse(null));
    }

    @Test
    public void testSelectMatchesSplitBasedSelect() {
        for (String accept : ACCEPT) {
            for (int i = 0; i < PRODUCES.size(); i++) {
                List<String> produces = PRODUCES.subList(i, PRODUCES.size());
                assertEquals(splitSelect(splitParse(List.of(accept)), produces),
                        Negotiation.select(List.of(accept), produces));
            }
        }
    }

    @Test
    public void testWithoutEntity() {
        assertEquals("application/geo+json", Negotiation.withoutEntity(List.of("application/geo+json, application/json;q=0.5")));
        assertEquals("application/json;charset=utf-8", Negotiation.withoutEntity(List.of("Text/HTML ; q=0.7 , application/JSON; charset=utf-8;q=0.9")));
        assertEquals("text/html", Negotiation.withoutEntity(List.of("*/*, text/html;q=0.5, application/json;q=0")));
        assertEquals("application/octet-stream", Negotiation.withoutEntity(null));
    }

    @Test
    public void testAcceptLanguages() {
        assertEquals(List.of("und"), Negotiation.acceptLanguages(null));
        assertEquals(List.of("sv", "en-GB", "fi", "und"), Negotiation.acceptLanguages("fi;q=0.5, *;q=0.1, sv, en-gb;q=1."));
        for (String invalid : new String[] { "!!bad", "fi;q=zz", "fi;q=2", "fi;q", "fi,,sv" }) {
            assertThrows(invalid, IllegalArgumentException.class, () -> Negotiation.acceptLanguages(invalid));
        }
    }

    // The split-based implementation this replaced, kept as the oracle

    private static List<Range> splitParse(List<String> accept) {
        List<Range> ranges = new ArrayList<>();
        if (accept == null || accept.isEmpty()) {
            ranges.add(new Range("*", "*", 1.0, 0));
            return ranges;
        }
        for (String value : accept) {
            for (String part : value.split(",")) {
                String[] p = part.split(";");
                String mediaType = p[0].trim().toLowerCase(Locale.ROOT);
                if (mediaType.isEmpty()) {
                    continue;
                }
                int slash = mediaType.indexOf('/');
                String type = slash < 0 ? mediaType : mediaType.substring(0, slash);
                String subtype = slash < 0 ? "*" : mediaType.substring(slash + 1);
                int specificity = "*".equals(type) ? 0 : "*".equals(subtype) ? 1 : 2;
                ranges.add(new Range(type, subtype, q(p), specificity));
            }
        }
        ranges.sort(Comparator.comparingDouble((Range r) -> -r.q()).thenComparingInt(r -> -r.specificity()));
        return ranges;
    }

    private static String splitSelect(List<Range> ranges, List<String> produces) {
        for (Range range : ranges) {
            if (range.q() <= 0) {
                continue;
            }
            for (String p : produces) {
                int semi = p.indexOf(';');
                String mt = (semi < 0 ? p : p.substring(0, semi)).trim().toLowerCase(Locale.ROOT);
                int slash = mt.indexOf('/');
                String t = mt.substring(0, slash);
                String s = mt.substring(slash + 1);
                if (("*".equals(range.type()) || range.type().equals(t))
                        && ("*".equals(range.subtype()) || range.subtype().equals(s))) {
                    return p;
                }
            }
        }
        return null;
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

}

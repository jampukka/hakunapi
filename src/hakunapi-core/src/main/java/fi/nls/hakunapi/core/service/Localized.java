package fi.nls.hakunapi.core.service;

import java.util.List;

/**
 * @param lang negotiated language, null when the resource is not localized
 * @param available languages the resource can be served in
 */
public record Localized<T>(T content, String lang, List<String> available) {

}

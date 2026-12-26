package fi.nls.hakunapi.core.extension;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.service.ServiceRequest;

/**
 * An {@link ApiExtension} some of whose collections have items that are not features. Their address is that of features,
 * /collections/{collectionId}/items, so the Features API passes on the ids that are not its own.
 */
public interface ItemsProvider {

    /**
     * @param itemId null for all items
     * @param negotiation gives the one of media types that the client prefers, null if it accepts none of them
     * @return null if the collection is not of this extension, or not for the one asking
     */
    public Answer getItems(FeatureServiceConfig service, String collectionId, String itemId, ServiceRequest request,
            Function<List<String>, String> negotiation);

    /**
     * @param entity bytes, a String or, for an error, a FeaturesException
     * @param headers of the response, besides the content type
     */
    public record Answer(int status, String contentType, Object entity, Map<String, String> headers) {

    }

}

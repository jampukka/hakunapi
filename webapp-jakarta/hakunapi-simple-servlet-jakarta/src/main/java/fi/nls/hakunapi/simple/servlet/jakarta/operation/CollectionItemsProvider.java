package fi.nls.hakunapi.simple.servlet.jakarta.operation;

import java.util.ArrayList;
import java.util.List;

import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Request;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.ResponseBuilder;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.core.UriInfo;
import jakarta.ws.rs.core.Variant;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.extension.ApiExtension;
import fi.nls.hakunapi.core.extension.ItemsProvider;

/**
 * An {@link ApiExtension} some of whose collections have items that are not features. JAX-RS cannot have two
 * resources at /collections/{collectionId}/items, so the Features operations pass on the ids that are not theirs.
 */
public interface CollectionItemsProvider {

    /** @return null if the collection is not of this extension, or not for the one asking */
    public Response getItems(FeatureServiceConfig service, String collectionId, UriInfo uriInfo, Request request,
            HttpHeaders headers, SecurityContext security);

    /** As {@link #getItems}, a 404 when it is the item that does not exist */
    public Response getItem(FeatureServiceConfig service, String collectionId, String itemId, UriInfo uriInfo,
            Request request, HttpHeaders headers, SecurityContext security);

    /** @param itemId null for all items */
    static Response find(FeatureServiceConfig service, String collectionId, String itemId, UriInfo uriInfo,
            Request request, HttpHeaders headers, SecurityContext security) {
        for (ApiExtension extension : service.getApiExtensions()) {
            if (extension instanceof ItemsProvider provider) {
                ItemsProvider.Answer answer = provider.getItems(service, collectionId, itemId,
                        OperationUtil.toServiceRequest(uriInfo, headers, security), types -> select(request, types));
                if (answer != null) {
                    return toResponse(answer);
                }
            }
            if (extension instanceof CollectionItemsProvider provider) {
                Response response = itemId == null
                        ? provider.getItems(service, collectionId, uriInfo, request, headers, security)
                        : provider.getItem(service, collectionId, itemId, uriInfo, request, headers, security);
                if (response != null) {
                    return response;
                }
            }
        }
        return OperationUtil.unknownCollection(service);
    }

    private static String select(Request request, List<String> types) {
        List<Variant> variants = new ArrayList<>(types.size());
        for (String type : types) {
            variants.add(new Variant(MediaType.valueOf(type), (String) null, null));
        }
        Variant best = request.selectVariant(variants);
        return best == null ? null : types.get(variants.indexOf(best));
    }

    private static Response toResponse(ItemsProvider.Answer answer) {
        ResponseBuilder response = Response.status(answer.status()).entity(answer.entity()).type(answer.contentType());
        answer.headers().forEach(response::header);
        return response.build();
    }

}

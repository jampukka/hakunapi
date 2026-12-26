package fi.nls.hakunapi.simple.servlet.jakarta;

import java.util.List;

import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.PreMatching;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response.Status;
import jakarta.ws.rs.ext.Provider;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.dispatcher.jakarta.AcceptRewrite;

/** See {@link AcceptRewrite} */
@Provider
@PreMatching
public class GlobalFQueryParamFilter implements ContainerRequestFilter {

    private final AcceptRewrite acceptRewrite;

    public GlobalFQueryParamFilter(FeatureServiceConfig service) {
        this.acceptRewrite = new AcceptRewrite(service);
    }

    @Override
    public void filter(ContainerRequestContext req) {
        String f = req.getUriInfo().getQueryParameters().getFirst(AcceptRewrite.F_QUERY_PARAM);
        try {
            List<String> accept = acceptRewrite.rewrite(f, req.getHeaders().getFirst(HttpHeaders.ACCEPT));
            if (accept != null) {
                req.getHeaders().put(HttpHeaders.ACCEPT, accept);
            }
        } catch (IllegalArgumentException e) {
            req.abortWith(ResponseUtil.exception(Status.BAD_REQUEST, e.getMessage()));
        }
    }

}

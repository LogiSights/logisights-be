package com.logisights.tracking;

import com.logisights.common.ApiException;
import com.logisights.parcel.entity.ParcelEntity;
import com.logisights.parcel.repository.ParcelRepository;
import com.logisights.parcel.repository.ParcelStatusHistoryRepository;
import io.vertx.core.http.HttpServerRequest;
import jakarta.annotation.security.PermitAll;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.config.inject.ConfigProperty;

@Path("/public/track")
@Produces(MediaType.APPLICATION_JSON)
@PermitAll
@ApplicationScoped
public class PublicTrackingResource {

    private final RateLimiter rateLimiter;

    @Inject
    ParcelRepository parcelRepository;

    @Inject
    ParcelStatusHistoryRepository historyRepository;

    PublicTrackingResource(@ConfigProperty(name = "public-tracking.requests-per-minute") int requestsPerMinute) {
        this.rateLimiter = new RateLimiter(requestsPerMinute);
    }

    @GET
    @Path("/{trackingId}")
    public PublicTrackingDto track(@PathParam("trackingId") String trackingId, @Context HttpServerRequest request) {
        // Slows down anyone guessing tracking IDs.
        if (!rateLimiter.allow(request.remoteAddress().host(), System.currentTimeMillis())) {
            throw new ApiException(Response.Status.TOO_MANY_REQUESTS, "Too many lookups. Try again in a minute");
        }
        ParcelEntity parcel = parcelRepository.findByTrackingId(trackingId.trim().toUpperCase())
                .orElseThrow(() -> ApiException.notFound("No parcel has this tracking ID"));
        return PublicTrackingDto.from(parcel, historyRepository.findByParcel(parcel.id));
    }
}

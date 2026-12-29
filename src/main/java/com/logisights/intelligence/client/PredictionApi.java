package com.logisights.intelligence.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.logisights.common.ParcelCity;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** The prediction service in the LogiSight repository, under Logisight/product/api.py. */
@RegisterRestClient(configKey = "prediction-api")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public interface PredictionApi {

    @POST
    @Path("/predict/eta")
    EtaReply estimate(@HeaderParam("X-Service-Key") String serviceKey, Booking booking);

    @POST
    @Path("/score/anomaly")
    AnomalyReply score(@HeaderParam("X-Service-Key") String serviceKey, Booking booking);

    /** Holds nothing that identifies a person. */
    record Booking(ParcelCity originCity, ParcelCity destinationCity, String parcelType, BigDecimal weightKg,
                   BigDecimal lengthCm, BigDecimal widthCm, BigDecimal heightCm, boolean pickupPoint,
                   Instant bookedAt, long senderBookings24h) {
    }

    /** The estimate is null for routes and parcel types the model has not learned. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record EtaReply(Estimate estimate) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Estimate(long lowMinutes, long highMinutes) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record AnomalyReply(double score, boolean flagged, List<String> reasons, String modelVersion) {
    }
}

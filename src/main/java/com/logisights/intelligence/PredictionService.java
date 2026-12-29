package com.logisights.intelligence;

import com.logisights.common.AfterCommit;
import com.logisights.intelligence.client.PredictionApi;
import com.logisights.intelligence.client.PredictionApi.Booking;
import com.logisights.intelligence.entity.ParcelAnomalyEntity;
import com.logisights.intelligence.repository.ParcelAnomalyRepository;
import com.logisights.notification.inbox.InboxService;
import com.logisights.parcel.entity.ParcelEntity;
import com.logisights.parcel.repository.ParcelRepository;
import io.quarkus.logging.Log;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.rest.client.inject.RestClient;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Asks the prediction service about parcels, in the background and after they are saved.
 * It is advice: when the service is missing or slow, nothing is stored and nothing else changes.
 */
@ApplicationScoped
public class PredictionService {

    private static final Duration DAY = Duration.ofDays(1);

    @RestClient
    PredictionApi api;

    @Inject
    AfterCommit afterCommit;

    @Inject
    ParcelRepository parcelRepository;

    @Inject
    ParcelAnomalyRepository anomalyRepository;

    @Inject
    InboxService inboxService;

    @ConfigProperty(name = "predictions.service-key")
    String serviceKey;

    /** Called once a parcel can move, because time spent waiting for payment says nothing about delivery. */
    public void estimateDelivery(ParcelEntity parcel, Instant start) {
        UUID parcelId = parcel.id;
        Booking booking = describe(parcel, start, 1);
        ask("delivery estimate for " + parcel.trackingId, () -> {
            var estimate = api.estimate(serviceKey, booking).estimate();
            if (estimate != null) {
                QuarkusTransaction.requiringNew().run(() -> parcelRepository.setEstimate(parcelId,
                        start.plus(Duration.ofMinutes(estimate.lowMinutes())),
                        start.plus(Duration.ofMinutes(estimate.highMinutes()))));
            }
        });
    }

    public void checkForAnomalies(ParcelEntity parcel) {
        UUID parcelId = parcel.id;
        long recent = parcelRepository.countBySenderSince(parcel.senderId, parcel.createdAt.minus(DAY));
        Booking booking = describe(parcel, parcel.createdAt, Math.max(1, recent));
        ask("anomaly check for " + parcel.trackingId, () -> {
            var reply = api.score(serviceKey, booking);
            ParcelAnomalyEntity anomaly = new ParcelAnomalyEntity();
            anomaly.parcelId = parcelId;
            anomaly.score = reply.score();
            anomaly.flagged = reply.flagged();
            anomaly.reasons = String.join("\n", reply.reasons());
            anomaly.modelVersion = reply.modelVersion();
            QuarkusTransaction.requiringNew().run(() -> {
                anomalyRepository.persist(anomaly);
                if (anomaly.flagged) {
                    inboxService.unusualBooking(parcelRepository.findById(parcelId), String.join(". ", reply.reasons()));
                }
            });
        });
    }

    private void ask(String description, Runnable question) {
        if (serviceKey.equals("changeme")) {
            return;
        }
        afterCommit.run(description, () -> {
            try {
                question.run();
            } catch (RuntimeException e) {
                Log.warn("No " + description + ": " + e);
            }
        });
    }

    private static Booking describe(ParcelEntity parcel, Instant bookedAt, long senderBookings) {
        return new Booking(parcel.originCity, parcel.city, parcel.parcelType, parcel.weightKg, parcel.lengthCm,
                parcel.widthCm, parcel.heightCm, parcel.pickupPointId != null, bookedAt, senderBookings);
    }
}

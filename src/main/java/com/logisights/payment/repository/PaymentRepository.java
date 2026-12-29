package com.logisights.payment.repository;

import java.time.Duration;
import java.time.Instant;
import jakarta.persistence.LockModeType;
import com.logisights.common.PaymentStatus;
import com.logisights.payment.entity.PaymentEntity;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
public class PaymentRepository implements PanacheRepositoryBase<PaymentEntity, UUID> {

    /** How long a prompt stays on the customer's phone before it is worth sending another. */
    private static final Duration PROMPT_LIFETIME = Duration.ofSeconds(90);

    /** Locks the row, so a callback delivered twice at once is still handled once. */
    public Optional<PaymentEntity> lockByProviderReference(String reference) {
        return find("providerReference", reference).withLock(LockModeType.PESSIMISTIC_WRITE).firstResultOptional();
    }

    /** Whether the customer may still be looking at a prompt for this parcel. */
    public boolean isPromptWaiting(UUID parcelId) {
        return count("parcelId = ?1 and status = ?2 and createdAt >= ?3", parcelId, PaymentStatus.PENDING,
                Instant.now().minus(PROMPT_LIFETIME)) > 0;
    }
}

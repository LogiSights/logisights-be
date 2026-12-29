package com.logisights.payment.repository;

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

    /** Locks the row, so a callback delivered twice at once is still handled once. */
    public Optional<PaymentEntity> lockByProviderReference(String reference) {
        return find("providerReference", reference).withLock(LockModeType.PESSIMISTIC_WRITE).firstResultOptional();
    }

    public boolean hasPendingSince(UUID parcelId, Instant since) {
        return count("parcelId = ?1 and status = ?2 and createdAt >= ?3", parcelId, PaymentStatus.PENDING, since) > 0;
    }
}

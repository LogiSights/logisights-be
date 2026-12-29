package com.logisights.cash;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Never changed after it is saved, so the ledger always shows how a balance came about. */
@Entity
@Table(name = "ledger_entries")
public class LedgerEntryEntity extends PanacheEntityBase {

    @Id
    @GeneratedValue
    public UUID id;

    @Column(name = "parcel_id")
    public UUID parcelId;

    @Column(name = "user_id")
    public UUID userId;

    @Enumerated(EnumType.STRING)
    public LedgerKind kind;

    @Column(name = "amount_kes")
    public BigDecimal amountKes;

    /** The M-Pesa code or bank reference of a payout. */
    public String reference;

    @Column(name = "created_by")
    public UUID createdBy;

    @Column(name = "created_at")
    public Instant createdAt = Instant.now();
}

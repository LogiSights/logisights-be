package com.logisights.intelligence.entity;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "parcel_anomalies")
public class ParcelAnomalyEntity extends PanacheEntityBase {

    @Id
    @Column(name = "parcel_id")
    public UUID parcelId;

    public double score;

    public boolean flagged;

    /** One reason per line. */
    public String reasons;

    @Column(name = "model_version")
    public String modelVersion;

    @Column(name = "created_at")
    public Instant createdAt = Instant.now();

    @Column(name = "reviewed_by")
    public UUID reviewedBy;

    @Column(name = "reviewed_at")
    public Instant reviewedAt;
}

package com.logisights.intelligence.repository;

import com.logisights.intelligence.entity.ParcelAnomalyEntity;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class ParcelAnomalyRepository implements PanacheRepositoryBase<ParcelAnomalyEntity, UUID> {

    public List<ParcelAnomalyEntity> findOpenFlags(int limit) {
        return find("flagged and reviewedAt is null", Sort.descending("createdAt")).page(0, limit).list();
    }
}

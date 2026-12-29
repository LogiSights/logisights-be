package com.logisights.auth.repository;

import com.logisights.auth.entity.UserEntity;
import com.logisights.common.ParcelCity;
import com.logisights.common.UserRole;
import com.logisights.common.UserStatus;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.LockModeType;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@ApplicationScoped
public class UserRepository implements PanacheRepositoryBase<UserEntity, UUID> {

    public Optional<UserEntity> findByEmail(String email) {
        return find("email", email.toLowerCase()).firstResultOptional();
    }

    public boolean existsByEmail(String email) {
        return count("email", email.toLowerCase()) > 0;
    }

    public Optional<UserEntity> lockDriver(UUID id) {
        return findByIdOptional(id, LockModeType.PESSIMISTIC_WRITE).filter(user -> user.role == UserRole.DRIVER);
    }

    /**
     * Locks every driver who can take a parcel in this city. Whoever holds the locks can count
     * open parcels and hand one out, knowing nobody else is giving the same driver another.
     */
    public List<UserEntity> lockOnlineDrivers(ParcelCity city) {
        return find("role = ?1 and status = ?2 and available = true and baseCity = ?3 order by id",
                UserRole.DRIVER, UserStatus.ACTIVE, city).withLock(LockModeType.PESSIMISTIC_WRITE).list();
    }

    public Map<UUID, String> namesById(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return list("id in ?1", ids).stream().collect(Collectors.toMap(user -> user.id, user -> user.name));
    }
}

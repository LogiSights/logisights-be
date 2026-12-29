package com.logisights.dispatch;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A single row, created by the migration. */
@Entity
@Table(name = "dispatch_settings")
public class DispatchSettingsEntity extends PanacheEntityBase {

    static final short ID = 1;

    @Id
    public short id;

    @Column(name = "auto_assign")
    public boolean autoAssign;
}

alter table parcels add column origin_city varchar(32) not null default 'NAIROBI';
alter table parcels alter column origin_city drop default;
alter table parcels add constraint chk_parcels_origin_city check (origin_city in ('NAIROBI', 'MOMBASA', 'KISUMU'));
alter table parcels add column paid_at timestamptz;

alter table parcels drop constraint chk_parcels_status;
alter table parcels add constraint chk_parcels_status check (status in
    ('PENDING', 'COLLECTED', 'IN_TRANSIT', 'OUT_FOR_DELIVERY', 'READY_FOR_PICKUP', 'DELIVERED', 'FAILED'));
alter table parcel_status_history drop constraint chk_psh_status;
alter table parcel_status_history add constraint chk_psh_status check (status in
    ('PENDING', 'COLLECTED', 'IN_TRANSIT', 'OUT_FOR_DELIVERY', 'READY_FOR_PICKUP', 'DELIVERED', 'FAILED'));

alter table users add column available boolean not null default false;

-- A parcel can only be waiting on one shelf at a time.
create unique index uq_pickup_inventory_waiting on pickup_inventory(parcel_id) where status = 'AWAITING_PICKUP';
-- A driver is paid once per parcel.
create unique index uq_driver_earnings_parcel on driver_earnings(parcel_id);
drop index idx_payments_provider_ref;
create unique index uq_payments_provider_ref on payments(provider_reference);

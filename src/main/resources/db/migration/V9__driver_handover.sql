-- A parcel between cities changes drivers in the destination city. ARRIVED means it is there and waits for that.
alter table parcels drop constraint chk_parcels_status;
alter table parcels add constraint chk_parcels_status check (status in
    ('PENDING', 'COLLECTED', 'IN_TRANSIT', 'ARRIVED', 'OUT_FOR_DELIVERY', 'READY_FOR_PICKUP', 'DELIVERED', 'FAILED'));
alter table parcel_status_history drop constraint chk_psh_status;
alter table parcel_status_history add constraint chk_psh_status check (status in
    ('PENDING', 'COLLECTED', 'IN_TRANSIT', 'ARRIVED', 'OUT_FOR_DELIVERY', 'READY_FOR_PICKUP', 'DELIVERED', 'FAILED'));

-- driver_id is who has the parcel. next_driver_id is who should take it over.
alter table parcels add column next_driver_id uuid references users(id);
alter table parcels add column handed_over_at timestamptz;
create index idx_parcels_next_driver on parcels(next_driver_id) where next_driver_id is not null;
create index idx_parcels_waiting_for_takeover on parcels(city) where status = 'ARRIVED' and handed_over_at is null;

-- The time limit for collecting counts from assigned_at, so parcels from before it existed start now.
update parcels set assigned_at = now() where driver_id is not null and assigned_at is null;

-- Two drivers can each earn from one parcel, once per part of the trip.
alter table driver_earnings add column leg varchar(32) not null default 'DELIVERY';
alter table driver_earnings alter column leg drop default;
alter table driver_earnings add constraint chk_driver_earnings_leg check (leg in ('DELIVERY', 'LONG_TRIP'));
drop index uq_driver_earnings_parcel;
create unique index uq_driver_earnings_parcel_leg on driver_earnings(parcel_id, leg);

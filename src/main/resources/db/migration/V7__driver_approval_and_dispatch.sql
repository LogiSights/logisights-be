-- New drivers and pickup agents wait for an admin. Accounts that already exist stay as they are.
alter table users drop constraint chk_users_status;
alter table users add constraint chk_users_status check (status in ('PENDING', 'ACTIVE', 'SUSPENDED'));

-- Where a driver collects parcels. Without one, a driver only gets parcels an admin picks for them.
alter table users add column base_city varchar(32);
alter table users add constraint chk_users_base_city check (base_city in ('NAIROBI', 'MOMBASA', 'KISUMU'));

alter table parcels add column assigned_at timestamptz;
alter table parcels add column auto_assigned boolean not null default false;
create index idx_parcels_waiting_for_driver on parcels(origin_city, paid_at)
    where driver_id is null and paid_at is not null and status = 'PENDING';

-- One row, so the switch survives a restart.
create table dispatch_settings (
    id smallint primary key check (id = 1),
    auto_assign boolean not null
);
insert into dispatch_settings (id, auto_assign) values (1, true);

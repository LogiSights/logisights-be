-- The entities map these columns as strings, which Postgres refuses to write into a
-- native enum column. Store them as varchar and keep the allowed values as checks.

alter table users alter column role type varchar(32) using role::text;
alter table users alter column status drop default;
alter table users alter column status type varchar(32) using status::text;
alter table users alter column status set default 'ACTIVE';
alter table users add constraint chk_users_role check (role in ('SENDER', 'DRIVER', 'PICKUP', 'ADMIN'));
alter table users add constraint chk_users_status check (status in ('ACTIVE', 'SUSPENDED'));

alter table pickup_points alter column city type varchar(32) using city::text;
alter table pickup_points add constraint chk_pickup_points_city check (city in ('NAIROBI', 'MOMBASA', 'KISUMU'));

alter table parcels alter column city type varchar(32) using city::text;
alter table parcels alter column status drop default;
alter table parcels alter column status type varchar(32) using status::text;
alter table parcels alter column status set default 'PENDING';
alter table parcels add constraint chk_parcels_city check (city in ('NAIROBI', 'MOMBASA', 'KISUMU'));
alter table parcels add constraint chk_parcels_status check (status in ('PENDING', 'IN_TRANSIT', 'DELIVERED', 'FAILED'));

alter table parcel_status_history alter column status type varchar(32) using status::text;
alter table parcel_status_history add constraint chk_psh_status
    check (status in ('PENDING', 'IN_TRANSIT', 'DELIVERED', 'FAILED'));

alter table pickup_inventory alter column status drop default;
alter table pickup_inventory alter column status type varchar(32) using status::text;
alter table pickup_inventory alter column status set default 'AWAITING_PICKUP';
alter table pickup_inventory add constraint chk_pickup_inventory_status
    check (status in ('AWAITING_PICKUP', 'PICKED_UP'));

alter table pickup_activity_log alter column action type varchar(32) using action::text;
alter table pickup_activity_log add constraint chk_pal_action check (action in ('CHECK_IN', 'CHECK_OUT'));

alter table payments alter column provider drop default;
alter table payments alter column provider type varchar(32) using provider::text;
alter table payments alter column provider set default 'MPESA';
alter table payments alter column status drop default;
alter table payments alter column status type varchar(32) using status::text;
alter table payments alter column status set default 'PENDING';
alter table payments add constraint chk_payments_provider check (provider in ('MPESA'));
alter table payments add constraint chk_payments_status check (status in ('PENDING', 'SUCCESS', 'FAILED'));

drop type user_role;
drop type user_status;
drop type parcel_city;
drop type parcel_status;
drop type payment_status;
drop type payment_provider;
drop type pickup_item_status;
drop type pickup_activity_action;

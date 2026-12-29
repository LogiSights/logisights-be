alter table parcels add column delivery_pin varchar(6);
-- Only parcels booked before PINs existed. New ones get a PIN from a secure source in the app.
update parcels set delivery_pin = lpad(floor(random() * 1000000)::int::text, 6, '0');
alter table parcels alter column delivery_pin set not null;
alter table parcels add column pin_failed_attempts int not null default 0;
alter table parcels add column pin_locked_until timestamptz;

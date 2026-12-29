-- Six more towns.
alter table parcels drop constraint chk_parcels_city;
alter table parcels add constraint chk_parcels_city check (city in
    ('NAIROBI', 'MOMBASA', 'KISUMU', 'NAKURU', 'ELDORET', 'THIKA', 'NAIVASHA', 'MACHAKOS', 'MALINDI'));
alter table parcels drop constraint chk_parcels_origin_city;
alter table parcels add constraint chk_parcels_origin_city check (origin_city in
    ('NAIROBI', 'MOMBASA', 'KISUMU', 'NAKURU', 'ELDORET', 'THIKA', 'NAIVASHA', 'MACHAKOS', 'MALINDI'));
alter table pickup_points drop constraint chk_pickup_points_city;
alter table pickup_points add constraint chk_pickup_points_city check (city in
    ('NAIROBI', 'MOMBASA', 'KISUMU', 'NAKURU', 'ELDORET', 'THIKA', 'NAIVASHA', 'MACHAKOS', 'MALINDI'));
alter table users drop constraint chk_users_base_city;
alter table users add constraint chk_users_base_city check (base_city in
    ('NAIROBI', 'MOMBASA', 'KISUMU', 'NAKURU', 'ELDORET', 'THIKA', 'NAIVASHA', 'MACHAKOS', 'MALINDI'));

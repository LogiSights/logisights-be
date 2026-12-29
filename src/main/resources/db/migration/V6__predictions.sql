-- When the parcel should reach the recipient, or be ready at its pickup point.
alter table parcels add column estimated_from timestamptz;
alter table parcels add column estimated_to timestamptz;

create table parcel_anomalies (
    parcel_id uuid primary key references parcels(id) on delete cascade,
    score double precision not null,
    flagged boolean not null,
    reasons text not null,
    model_version varchar(64) not null,
    created_at timestamptz not null default now(),
    reviewed_by uuid references users(id),
    reviewed_at timestamptz
);
create index idx_parcel_anomalies_open on parcel_anomalies(created_at) where flagged and reviewed_at is null;

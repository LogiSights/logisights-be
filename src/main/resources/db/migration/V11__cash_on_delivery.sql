-- The recipient can pay the delivery fee, the price of the goods, or both when they get the parcel.
alter table parcels add column fee_payer varchar(16) not null default 'SENDER';
alter table parcels add constraint chk_parcels_fee_payer check (fee_payer in ('SENDER', 'RECIPIENT'));
alter table parcels add column goods_amount_kes numeric(12,2) not null default 0;
alter table parcels add constraint chk_parcels_goods_amount check (goods_amount_kes between 0 and 100000);
alter table parcels add column collected_at timestamptz;

-- When a driver may collect the parcel: once the sender has paid, or at booking when the recipient pays.
alter table parcels add column ready_at timestamptz;
update parcels set ready_at = paid_at;
drop index idx_parcels_waiting_for_driver;
create index idx_parcels_waiting_for_driver on parcels(origin_city, ready_at)
    where driver_id is null and ready_at is not null and status = 'PENDING';

alter table payments add column purpose varchar(16) not null default 'FEE';
alter table payments add constraint chk_payments_purpose check (purpose in ('FEE', 'COLLECTION'));
alter table payments add column requested_by uuid references users(id);
update payments set requested_by = (select sender_id from parcels where parcels.id = payments.parcel_id);
alter table payments alter column requested_by set not null;

-- Money we hold for others. Rows are only ever added: a debt is settled by a second row for the same parcel.
create table ledger_entries (
    id uuid primary key default uuid_generate_v4(),
    parcel_id uuid not null references parcels(id),
    user_id uuid not null references users(id),
    kind varchar(16) not null,
    amount_kes numeric(12,2) not null check (amount_kes > 0),
    reference varchar(64),
    created_by uuid not null references users(id),
    created_at timestamptz not null default now(),
    constraint chk_ledger_kind check (kind in ('CASH_COLLECTED', 'CASH_HANDED_IN', 'GOODS_OWED', 'GOODS_PAID_OUT')),
    constraint uq_ledger_parcel_kind unique (parcel_id, kind)
);
create index idx_ledger_user on ledger_entries(user_id, kind);

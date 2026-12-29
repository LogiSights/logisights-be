-- The inbox each signed-in person sees in the app. Recipients have no account, so they get SMS and email instead.
create table notifications (
    id uuid primary key default uuid_generate_v4(),
    user_id uuid not null references users(id) on delete cascade,
    type varchar(32) not null,
    title varchar(255) not null,
    body text,
    link varchar(255) not null,
    read_at timestamptz,
    created_at timestamptz not null default now(),
    constraint chk_notifications_type check (type in ('ACTION', 'UPDATE', 'PAYMENT'))
);
create index idx_notifications_user on notifications(user_id, created_at desc);
create index idx_notifications_unread on notifications(user_id) where read_at is null;

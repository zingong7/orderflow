create table product (
    id                 uuid primary key,
    sku                varchar(64)    not null unique,
    name               varchar(255)   not null,
    price              numeric(19, 2) not null,
    available_quantity integer        not null check (available_quantity >= 0),
    reserved_quantity  integer        not null check (reserved_quantity >= 0),
    created_at         timestamptz    not null,
    updated_at         timestamptz    not null,
    version            bigint         not null default 0
);

create table reservation (
    id         uuid primary key,
    -- one reservation per order, enforced by the database rather than by the consumer
    order_id   uuid        not null unique,
    status     varchar(20) not null,
    created_at timestamptz not null
);

create table reservation_item (
    id             uuid primary key,
    reservation_id uuid    not null references reservation (id) on delete cascade,
    product_id     uuid    not null,
    quantity       integer not null check (quantity > 0)
);

create index idx_reservation_item_reservation on reservation_item (reservation_id);

create table outbox_event (
    id             uuid primary key,
    aggregate_type varchar(50)  not null,
    aggregate_id   varchar(100) not null,
    topic          varchar(200) not null,
    payload        text         not null,
    created_at     timestamptz  not null,
    published_at   timestamptz
);

create index idx_outbox_unpublished on outbox_event (created_at) where published_at is null;

create table processed_event (
    event_id     uuid primary key,
    processed_at timestamptz not null
);

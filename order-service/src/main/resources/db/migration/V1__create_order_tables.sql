create table orders (
    id               uuid primary key,
    customer_id      varchar(100)   not null,
    status           varchar(20)    not null,
    total_amount     numeric(19, 2) not null,
    rejection_reason varchar(500),
    created_at       timestamptz    not null,
    updated_at       timestamptz    not null,
    version          bigint         not null default 0
);

create index idx_orders_customer on orders (customer_id, created_at desc);

create table order_item (
    id         uuid primary key,
    order_id   uuid           not null references orders (id) on delete cascade,
    product_id uuid           not null,
    quantity   integer        not null check (quantity > 0),
    unit_price numeric(19, 2) not null
);

create index idx_order_item_order on order_item (order_id);

create table outbox_event (
    id             uuid primary key,
    aggregate_type varchar(50)  not null,
    aggregate_id   varchar(100) not null,
    topic          varchar(200) not null,
    payload        text         not null,
    created_at     timestamptz  not null,
    published_at   timestamptz
);

-- the relay only ever scans for undelivered rows, so keep the index narrow
create index idx_outbox_unpublished on outbox_event (created_at) where published_at is null;

create table processed_event (
    event_id     uuid primary key,
    processed_at timestamptz not null
);

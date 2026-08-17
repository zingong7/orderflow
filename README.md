# OrderFlow

A distributed order and inventory platform built around two Spring Boot services
that coordinate over Kafka. Placing an order and reserving the stock for it are
separate transactions in separate databases, so the interesting part of this
project is what happens when one of them fails.

Stack: Java 21, Spring Boot 3.3, PostgreSQL, Apache Kafka, Redis, Docker, Jenkins.

## Services

| Service | Port | Owns | Notes |
|---------|------|------|-------|
| `order-service` | 8081 | `orderflow_orders` | Order lifecycle, publishes `OrderCreated`, settles on inventory's reply |
| `inventory-service` | 8082 | `orderflow_inventory` | Product catalogue, stock reservation, Redis-cached reads |
| `orderflow-common` | — | — | Event contracts shared by both services |

Neither service reads the other's database. Everything crosses the boundary as
an event.

## How an order settles

```mermaid
sequenceDiagram
    participant C as Client
    participant O as order-service
    participant K as Kafka
    participant I as inventory-service

    C->>O: POST /api/orders
    Note over O: order + outbox row<br/>committed together
    O-->>C: 201 PENDING
    O->>K: OrderCreated (via outbox relay)
    K->>I: OrderCreated
    Note over I: lock rows, check stock,<br/>reserve + outbox row<br/>committed together
    alt stock available
        I->>K: StockReserved
        K->>O: StockReserved
        Note over O: PENDING -> CONFIRMED
    else short, or price moved
        I->>K: StockRejected
        K->>O: StockRejected
        Note over O: PENDING -> REJECTED
    end
```

The order is `PENDING` the moment the API returns. It becomes `CONFIRMED` or
`REJECTED` only once inventory has replied. Clients poll `GET /api/orders/{id}`.

## Design notes

**Transactional outbox.** A service that writes its database and then publishes
to Kafka has two ways to lie: it can commit and crash before publishing, or
publish and then roll back. Both services write the event to an `outbox_event`
row inside the same transaction as the business change. A scheduled relay drains
that table onto Kafka and marks rows published. Nothing is ever published for
work that did not commit, and nothing that committed goes unannounced.

The relay claims rows with `SELECT ... FOR UPDATE SKIP LOCKED`, so multiple
replicas can drain concurrently without handing the same row to two publishers.

**At-least-once, and the code admits it.** A broker ack lost after the send but
before the commit means the row is republished on the next tick. Every consumer
therefore dedupes on `event_id` via a `processed_event` table, and
`reservation.order_id` carries a unique constraint so a redelivery that somehow
arrives with a fresh event id still cannot reserve the same stock twice.

**Deterministic lock ordering.** Stock rows are locked with `order by id` before
any are decremented. Two orders touching the same pair of products acquire those
locks in the same sequence and cannot deadlock each other.

**Cache eviction after commit, not during.** Dropping a Redis key while the
writing transaction is still open leaves a window where a concurrent reader
repopulates the cache from the pre-commit snapshot, pinning a stale stock count
for the whole TTL. Eviction is registered as an `afterCommit` callback instead.

**Price is re-checked at reservation.** The order carries the price the customer
was quoted. Inventory compares it against the catalogue before reserving and
rejects the order if it has moved, so a stale checkout page cannot lock in an old
amount.

## Running it

Needs Docker Desktop (WSL2 on Windows) and JDK 21.

```bash
docker compose up -d --build
```

Postgres comes up with both databases, Kafka runs in KRaft mode without
ZooKeeper, and Flyway applies each service's schema at startup.

The `orderflow`/`orderflow` database credentials in `docker-compose.yml` and the
`application.yml` files are local development defaults, not secrets. Both services
read `DB_URL`, `DB_USER` and `DB_PASSWORD` from the environment, so a real
deployment supplies its own and never touches these.

Add a product:

```bash
curl -X POST http://localhost:8082/api/products -H 'Content-Type: application/json' -d '{"sku":"WIDGET-1","name":"Widget","price":19.99,"availableQuantity":100}'
```

Place an order against it, substituting the returned product id:

```bash
curl -X POST http://localhost:8081/api/orders -H 'Content-Type: application/json' -d '{"customerId":"cust-1","lines":[{"productId":"<PRODUCT_ID>","quantity":2,"unitPrice":19.99}]}'
```

Then read the order back and watch it move from `PENDING` to `CONFIRMED`:

```bash
curl http://localhost:8081/api/orders/<ORDER_ID>
```

## API

**order-service**

| Method | Path | Purpose |
|--------|------|---------|
| POST | `/api/orders` | Place an order |
| GET | `/api/orders/{id}` | Read one order |
| GET | `/api/orders?customerId=` | Orders for a customer |

**inventory-service**

| Method | Path | Purpose |
|--------|------|---------|
| GET | `/api/products` | List the catalogue |
| GET | `/api/products/{id}` | Read one product (Redis cached) |
| POST | `/api/products` | Add a product |
| POST | `/api/products/{id}/restock` | Raise available stock |

Both expose `/actuator/health`.

## Tests

```bash
mvn test
```

Unit and web-layer tests. No Docker required.

```bash
mvn verify
```

Adds the Testcontainers integration tests, which start real Postgres, Kafka and
Redis containers and drive the saga end to end — including redelivery, so the
idempotency guards are exercised rather than assumed. Unit and integration
coverage are merged and checked against an 85% line minimum; the build fails
below it. Only `*Application` classes and `config/` are excluded, so the domain
rules count toward the gate.

## Benchmark

`benchmark/` runs identical k6 load against the product read path twice, once
with `CACHE_TYPE=none` and once with Redis, and reports the difference at p95.
See `benchmark/README.md`. Any latency figure quoted about this project should
come from a run on the hardware being discussed.

## CI

`Jenkinsfile` builds, runs unit tests, runs the integration tests and coverage
gate, publishes the JaCoCo reports, builds both images and pushes them on `main`.
The agent needs a Docker socket for Testcontainers. A local controller is in
`docker-compose.ci.yml`.

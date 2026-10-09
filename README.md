# micro-service-ecom

A small **e-commerce style microservices playground** built with Spring Boot. The repository is a
collection of six independent Maven projects (no parent/aggregator POM) — each service lives in its
own directory with its own `pom.xml` and Maven wrapper and is built/run individually.

The core demo: a **customer-service** owns customers, an **inventory-service** owns products, and a
**bulling-service** (sic — a typo for "billing" kept for compatibility) aggregates them into bills by
calling both services over HTTP with **OpenFeign**. Around the core there are two infrastructure /
experimental modules: a **config-service** (Spring Cloud Config Server), an **emsi-bot** (Spring AI
chatbot backed by Google Gemini) and **spring-kafka** (an empty Spring Boot app plus a Docker Compose
file for a local Kafka broker).

All persistence is **in-memory H2** — every service re-seeds its data at startup and loses it on
restart. This repo is a learning/prototype project, not production software.

## Architecture

| Module | Port | Spring Boot | Java | Role |
|---|---|---|---|---|
| `config-service` | 9999 | 4.0.0 | 17 | Spring Cloud Config Server, serves the local `config-repo/` directory |
| `customer-service` | 8081 | 3.5.6 | 21 | Customers; Spring Data REST at `/api/customers`, custom `/testConfig` |
| `inventory-service` | 8082 | 3.5.7 | 17 | Products; Spring Data REST at `/api/products`, custom `/products` |
| `bulling-service` | 8083 | 3.5.7 | 17 | Bills; aggregates customers + products via OpenFeign, `GET /bills/{id}` |
| `emsi-bot` | 8080 (default) | 4.0.1 | 17 | `GET /chat?message=...` → Google Gemini reply (Spring AI) |
| `spring-kafka` | 8080 (default) | 4.0.0 | 17 | Kafka sandbox: `compose.yml` broker + empty Spring Boot app |

Notes:

- Each service owns its **own H2 in-memory database** (no `spring.datasource.*` anywhere; Hibernate
  auto-DDL) and is seeded by a `CommandLineRunner` at startup.
- `customer-service` and `inventory-service` mount their Spring Data REST exports under **`/api`**
  (`spring.data.rest.base-path=/api`) — the paths the billing Feign clients call. The hand-written
  `/products` controller of `inventory-service` stays at `/products`.
- **No API gateway** and **no Eureka server** exist in this repository — every service is reached
  directly on its own port (see [Known limitations](#known-limitations)).
- `emsi-bot` and `spring-kafka` both default to port 8080 and cannot run at the same time.

## Request flow (billing)

`bulling-service` is the only service that calls other services:

1. Start `config-service` (optional, 9999), `customer-service` (8081), `inventory-service` (8082),
   then `bulling-service` (8083).
2. On startup, `BullingServiceApplication` calls
   - `CustomerRestClient` (`@FeignClient(name = "customer-service")`) → `GET /api/customers`, and
   - `ProductRestClient` (`@FeignClient(name = "inventory-service")`) → `GET /api/products`
   (both Spring Data REST exports, returned as HATEOAS `PagedModel` payloads).
3. For every customer it creates a `Bill` (today's date + the customer id); for every product it adds
   a `ProductItem` line with a random quantity 1–10 and the product's unit price.
4. A client calls `GET http://localhost:8083/bills/{id}`; `BillRestController` loads the bill, fetches
   the customer from `customer-service` through the Feign client, and returns the bill with its line
   items and the hydrated customer.

## Prerequisites

- **JDK 21** — `customer-service` compiles with `--release 21`; the other modules target 17 and
  compile fine on a 21 JDK. CI builds everything with Temurin 21.
- Network access to **Maven Central** (each module ships a Maven wrapper; no local Maven install
  needed).
- **Docker** — only for the Kafka broker in `spring-kafka`.
- A **Google Gemini API key** — only for `emsi-bot`'s `/chat` endpoint.

There is **no root aggregator POM**: build each service separately, from the repo root.

## Build & run

### Build a module

Windows (PowerShell), e.g. `bulling-service`:

```powershell
cd bulling-service
.\mvnw.cmd -DskipTests compile      # compile only
.\mvnw.cmd clean package            # full build (runs tests)
```

macOS/Linux, e.g. `bulling-service`:

```bash
cd bulling-service
./mvnw -DskipTests compile
./mvnw clean package
```

### Run a module

```powershell
cd bulling-service
.\mvnw.cmd spring-boot:run
```

```bash
cd bulling-service
./mvnw spring-boot:run
```

### Suggested startup order (billing demo)

```bash
cd config-service     && ./mvnw spring-boot:run   # optional; port 9999
cd customer-service   && ./mvnw spring-boot:run   # port 8081
cd inventory-service  && ./mvnw spring-boot:run   # port 8082
cd bulling-service    && ./mvnw spring-boot:run   # port 8083, seeds bills on start
```

> As delivered, `bulling-service` resolves `customer-service` / `inventory-service` through service
> **discovery**, and this repository does not include a discovery server — see
> [Known limitations](#known-limitations) before expecting the seeding step to succeed.

Endpoints once running:

| URL | What it returns |
|---|---|
| `GET http://localhost:8081/api/customers` | Customers (Spring Data REST, HATEOAS paged) |
| `GET http://localhost:8081/api/customers/{id}` | A single customer (used by billing's Feign client) |
| `GET http://localhost:8081/testConfig` | Config-server-bound params (`customer.params.x/.y`) |
| `GET http://localhost:8082/api/products` | Products (Spring Data REST) |
| `GET http://localhost:8082/products` | Products (custom controller, CORS open) |
| `GET http://localhost:8083/bills/{id}` | A bill + its line items + its customer (via Feign) |

### Optional services

```bash
cd emsi-bot      && ./mvnw spring-boot:run      # set GEMINI_API_KEY first (see below)
cd spring-kafka  && docker compose up           # zookeeper + Kafka broker on localhost:9092
cd spring-kafka  && ./mvnw spring-boot:run      # empty app, just boots
```

## Config-service setup

`config-service` is a Spring Cloud Config Server that serves configuration from the **`config-repo/`
directory committed at the repository root** (previously it pointed at a hard-coded path on the
original author's machine, which did not exist in this repository). It uses the Config Server's
**native (filesystem) backend**, so the directory does not need to be a git repository:

```properties
spring.profiles.active=native
spring.cloud.config.server.native.search-locations=file:${CONFIG_REPO_PATH:../config-repo}
```

- Run it **from its own directory** (`cd config-service && ./mvnw spring-boot:run`) so the relative
  default `../config-repo` resolves.
- If you start it from a different working directory, set the `CONFIG_REPO_PATH` environment
  variable to the absolute path of `config-repo/`.
- Files are named per consuming service, e.g. `config-repo/customer-service.properties` supplies
  `customer.params.x` / `customer.params.y`, which `customer-service` binds into
  `CustomerConfigParams` and exposes via `GET /testConfig` (`@RefreshScope`).

Consumers declare `spring.config.import=optional:configserver:http://localhost:9999` — the import is
`optional:`, so services still boot when the config server is not running.

## emsi-bot setup (Gemini)

The Gemini API key is **never committed**; it is read from the `GEMINI_API_KEY` environment variable:

```powershell
$env:GEMINI_API_KEY = "your-key"      # Windows PowerShell
cd emsi-bot; .\mvnw.cmd spring-boot:run
```

```bash
export GEMINI_API_KEY="your-key"      # macOS/Linux
cd emsi-bot && ./mvnw spring-boot:run
```

The app starts without a key, but `GET /chat?message=hello` only works once a valid key is provided.
The default model is `gemini-1.5-flash` (`spring.ai.google.genai.chat.options.model`); update it to a
current Gemini model id if needed.

## Known limitations

- **Version drift (deliberately not mass-upgraded).** The six modules use Spring Boot 3.5.6 / 3.5.7 /
  4.0.0 / 4.0.1, Spring Cloud 2025.0.0 / 2025.1.0 and Java 17 / 21. They build and are meant to run
  independently, so versions were aligned only where trivially safe (e.g. the
  `spring-cloud-dependencies` BOM in `customer-service`) instead of upgrading everything. CI builds
  all modules with **JDK 21**, which satisfies every `--release` level in the repo.
- **No Eureka server / no API gateway.** Four services declare the Eureka *client* dependency, but no
  discovery server module exists here. Feign resolves `customer-service` / `inventory-service` by
  service name through discovery, so with nothing on `localhost:8761` the `bulling-service` seeding
  step (and any `/bills/{id}` call) fails with "no instances available". To run the full demo you
  must either run your own Eureka server or configure static instances, e.g. add to
  `bulling-service`'s `application.properties` (or pass as `--spring-boot.run.arguments`):
  ```properties
  spring.cloud.discovery.client.simple.instances.customer-service[0].uri=http://localhost:8081
  spring.cloud.discovery.client.simple.instances.inventory-service[0].uri=http://localhost:8082
  ```
- **Fragile billing seed.** The `bulling-service` seeding runner calls both other services at every
  startup; if either is down, the app crashes (there is no error handling on the Feign calls).
- **In-memory storage everywhere.** H2 is embedded and per-service; all data is lost on restart and
  re-seeded.
- **Kafka sandbox is empty.** `spring-kafka` ships only a `compose.yml` (Confluent Kafka + Zookeeper)
  and an empty application class — no producer/consumer/streams code exists and no other service
  talks to Kafka.
- **Port clash.** `emsi-bot` and `spring-kafka` both default to port 8080.
- **No aggregator POM, minimal tests.** Modules are versioned independently; tests are the generated
  `contextLoads()` only, so CI runs `compile` (tests are not executed).
- **Naming.** The `bulling-service` module and the `entites` packages are misspellings kept as-is to
  avoid breaking the existing code layout.

## Continuous integration

`.github/workflows/ci.yml` builds **all six modules** with their own Maven wrappers
(`.mvnw.cmd -DskipTests compile`) on Temurin JDK 21, for every push and pull request. All modules
compile successfully with this command; none are excluded.

## License

[MIT](LICENSE) — Copyright (c) 2026 mohamed bakrim.

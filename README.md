# Global Trade Intelligence (GTIE)

Global Trade Intelligence is a Spring Boot backend for turning official trade statistics into validated, traceable analytical data. The current codebase establishes the database schema, reference-data resolution, CSV ingestion workflow, a strict Comtrade JSON preview parser, and the foundation for a pure in-memory Phase 3 normalization and HS2 aggregation engine.

The project is under active development and currently targets backend-only foundations; a dashboard and full production persistence for analytical results have not been started.

## Current status

| Area | Status |
|---|---|
| Database schema and seed migrations | Implemented |
| CSV trade-data ingestion | Implemented |
| Reporter/partner reference-data loading and resolution | Implemented |
| Comtrade goods preview JSON parser | Implemented and accepted |
| Analytics math utilities | Implemented |
| Phase 3 normalization and HS2 aggregation | Design complete; implementation pending |
| Streaming Comtrade parser | Designed; not implemented |
| Dashboard/frontend | Not started |

Last verified test run: **20 test classes, 78 tests, 0 failures, 0 errors, 0 skipped**.

## Features

- **Trade CSV ingestion** — upload trade CSV files, validate rows, store raw and normalized records, and reject duplicate batches by SHA-256 checksum.
- **Reference-data resolution** — load official reporter and partner reference snapshots into PostgreSQL and resolve external codes fail-closed for annual observations, preserving snapshot IDs and checksums.
- **Comtrade preview parsing** — strict parsing of the official 47-field Comtrade Plus goods preview schema, including raw JSON row slicing, validation of envelope and row contracts, and fixture-backed tests.
- **Analytics foundations** — reusable analytics formulas and schema objects for annual trade summaries, market share, and computation runs.
- **Traceability-first design** — future analytical aggregation is designed around source-row provenance, reference snapshots, exact decimal arithmetic, and explicit exclusion/reconciliation statuses.

## Technology stack

- Java 21
- Spring Boot 3.5.16
- Maven
- Spring Web, Validation, JDBC, Data JPA, Actuator
- PostgreSQL with Flyway migrations
- Embedded PostgreSQL for integration tests
- Apache Commons CSV
- JUnit 5 / Spring Boot Test

## Project layout

```text
backend/
  pom.xml
  src/main/java/com/gtie/
    common/       # shared exceptions, handlers, analytics math
    comtrade/     # strict Comtrade preview JSON parser
    config/       # local/dev configuration
    ingestion/    # CSV ingestion workflow and persistence
    market/       # analytics service foundation
    reference/    # official reporter/partner reference loading and resolution
  src/main/resources/
    application.yml
    db/migration/ # Flyway migrations V1-V4
  src/test/
    java/         # unit and integration tests
    resources/    # official reference and Comtrade fixtures
PHASE3_DESIGN_README.md  # detailed Phase 3 design and open implementation notes
temp/                    # local research fixtures and analysis scripts
```

## Getting started

### Prerequisites

- JDK 21
- Maven 3.9+
- PostgreSQL 16 for running the application (the test suite uses embedded PostgreSQL)

### Configuration

The backend reads these environment variables, with local defaults in `backend/src/main/resources/application.yml`:

| Variable | Default | Purpose |
|---|---|---|
| `SERVER_PORT` | `8080` | HTTP server port |
| `DB_URL` | `jdbc:postgresql://localhost:5432/gtie` | PostgreSQL JDBC URL |
| `DB_USER` | `gtie` | Database username |
| `DB_PASSWORD` | `gtie` | Database password |
| `GTIE_STORAGE_DIR` | `./data/raw` | Local raw-file storage directory |

Flyway creates the `raw`, `core`, `analytics`, and `intelligence` schemas and applies migrations on startup. Raw files and build output are intentionally ignored by Git.

### Run the backend

From the `backend` directory:

```powershell
mvn spring-boot:run
```

The application exposes:

- `POST /api/v1/ingestion/import` — multipart CSV import endpoint
- Actuator health/info endpoints

### Run tests

```powershell
cd backend
mvn -q test
```

The integration tests use embedded PostgreSQL and do not require Docker.

## Implemented modules

### Ingestion

`com.gtie.ingestion` handles multipart CSV uploads through `IngestionController`, validates and parses rows with `CsvTradeParser` and `TradeCsvValidator`, persists batches/raw rows/normalized records through `IngestionRepository` and `IngestionBatchStore`, and manages orchestration in `IngestionService`.

### Reference data

`com.gtie.reference` contains official reporter and partner snapshot loading plus fail-closed resolution:

- `ReferenceDataLoader` stores checksummed snapshots.
- `ReporterReferenceResolver` and `PartnerReferenceResolver` resolve external codes for a year.
- `ReferenceResolution` carries resolved country identity, snapshot ID, snapshot SHA-256 checksum, and explicit issue codes.

### Comtrade JSON adapter

`com.gtie.comtrade` contains strict parsing for the captured Comtrade Plus goods preview response:

- strict envelope and 47-field row schema validation;
- explicit rejection of malformed JSON, unknown fields, missing fields, duplicate fields, wrong types, and count mismatches;
- distinct handling of Comtrade error responses;
- exact `rawJson` row capture from the original response, including Unicode and escape-sequence fidelity;
- byte-offset/character-offset safety and fixture-backed tests.

The existing whole-response parser is suitable for previews and tests. Full-dataset ingestion will require a separate streaming API; detailed scalability measurements and design notes are in [PHASE3_DESIGN_README.md](PHASE3_DESIGN_README.md).

## Database

Flyway migrations live in `backend/src/main/resources/db/migration/`:

- `V1__schema.sql` — schemas and core/raw/analytics tables
- `V2__countries.sql` — country reference seed data
- `V3__hs_master_and_commodities.sql` — HS versions, HS codes, curated commodities
- `V4__reference_data.sql` — reference snapshot tables

## Next steps

1. Implement the pure in-memory Phase 3 normalization and HS2 aggregation engine.
2. Verify and add official quantity-unit reference data for physical measurement validation.
3. Add persistence and a separate provenance store for analytical groups.
4. Build the streaming Comtrade parser for full-dataset ingestion.
5. Implement dashboard and intelligence-layer features.

For the full design decisions, policy definitions, fixture evidence, and test plan, see [PHASE3_DESIGN_README.md](PHASE3_DESIGN_README.md).

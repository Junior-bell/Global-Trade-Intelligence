-- GTIE v0.1 schema. Flyway owns all DDL.
CREATE SCHEMA IF NOT EXISTS raw;
CREATE SCHEMA IF NOT EXISTS core;
CREATE SCHEMA IF NOT EXISTS analytics;
CREATE SCHEMA IF NOT EXISTS intelligence;

CREATE TABLE core.country (
    id          BIGSERIAL PRIMARY KEY,
    iso3        VARCHAR(3) NOT NULL UNIQUE,
    m49_code    VARCHAR(3) NOT NULL UNIQUE,
    name        TEXT NOT NULL,
    is_world    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE core.hs_version (
    code            VARCHAR(16) PRIMARY KEY,
    name            TEXT NOT NULL,
    effective_from  INT NOT NULL,
    effective_to    INT,
    description     TEXT
);

CREATE TABLE core.hs_code (
    id            BIGSERIAL PRIMARY KEY,
    version_code  VARCHAR(16) NOT NULL REFERENCES core.hs_version(code),
    code          VARCHAR(12) NOT NULL,
    level         INT NOT NULL,
    description   TEXT NOT NULL,
    parent_code   VARCHAR(12),
    UNIQUE (version_code, code)
);

CREATE TABLE core.commodity (
    id           BIGSERIAL PRIMARY KEY,
    code         VARCHAR(2) NOT NULL UNIQUE,
    name         TEXT NOT NULL,
    description  TEXT,
    active       BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE raw.import_batch (
    id                BIGSERIAL PRIMARY KEY,
    source_name       TEXT NOT NULL,
    source_url        TEXT,
    hs_version        VARCHAR(16) NOT NULL REFERENCES core.hs_version(code),
    original_filename TEXT NOT NULL,
    checksum_sha256   VARCHAR(64) NOT NULL UNIQUE,
    storage_path      TEXT NOT NULL,
    status            VARCHAR(32) NOT NULL,
    total_rows        INT NOT NULL DEFAULT 0,
    accepted_rows     INT NOT NULL DEFAULT 0,
    rejected_rows     INT NOT NULL DEFAULT 0,
    duplicate_rows    INT NOT NULL DEFAULT 0,
    notes             TEXT,
    error_message     TEXT,
    imported_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    completed_at      TIMESTAMPTZ
);

CREATE TABLE raw.source_file (
    id            BIGSERIAL PRIMARY KEY,
    batch_id      BIGINT NOT NULL REFERENCES raw.import_batch(id) ON DELETE CASCADE,
    filename      TEXT NOT NULL,
    content_type  TEXT,
    size_bytes    BIGINT NOT NULL,
    sha256        VARCHAR(64) NOT NULL,
    storage_path  TEXT NOT NULL,
    source_name   TEXT NOT NULL,
    source_url    TEXT,
    retrieved_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE raw.raw_trade_record (
    id             BIGSERIAL PRIMARY KEY,
    batch_id       BIGINT NOT NULL REFERENCES raw.import_batch(id) ON DELETE CASCADE,
    source_file_id BIGINT NOT NULL REFERENCES raw.source_file(id) ON DELETE CASCADE,
    row_number     INT NOT NULL,
    reporter_raw   TEXT,
    partner_raw    TEXT,
    year_raw       TEXT,
    flow_raw       TEXT,
    hs_code_raw    TEXT,
    trade_value_raw TEXT,
    net_weight_raw TEXT,
    quantity_raw   TEXT,
    raw_json       JSONB,
    status         VARCHAR(16) NOT NULL,
    issue_summary  TEXT,
    trade_record_id BIGINT
);
CREATE INDEX idx_raw_record_batch ON raw.raw_trade_record(batch_id);

CREATE TABLE raw.validation_issue (
    id             BIGSERIAL PRIMARY KEY,
    batch_id       BIGINT NOT NULL REFERENCES raw.import_batch(id) ON DELETE CASCADE,
    raw_record_id  BIGINT NOT NULL REFERENCES raw.raw_trade_record(id) ON DELETE CASCADE,
    row_number     INT NOT NULL,
    field          TEXT,
    code           TEXT NOT NULL,
    message        TEXT NOT NULL,
    severity       VARCHAR(16) NOT NULL DEFAULT 'ERROR'
);
CREATE INDEX idx_validation_issue_batch ON raw.validation_issue(batch_id);

CREATE TABLE core.trade_record (
    id                    BIGSERIAL PRIMARY KEY,
    raw_record_id         BIGINT NOT NULL UNIQUE REFERENCES raw.raw_trade_record(id),
    batch_id              BIGINT NOT NULL REFERENCES raw.import_batch(id),
    reporter_country_id   BIGINT NOT NULL REFERENCES core.country(id),
    partner_country_id    BIGINT NOT NULL REFERENCES core.country(id),
    partner_is_world      BOOLEAN NOT NULL DEFAULT FALSE,
    year                  INT NOT NULL CHECK (year BETWEEN 2021 AND 2025),
    flow                  VARCHAR(10) NOT NULL CHECK (flow IN ('IMPORT', 'EXPORT')),
    hs_version_code       VARCHAR(16) NOT NULL REFERENCES core.hs_version(code),
    hs_code_id            BIGINT NOT NULL REFERENCES core.hs_code(id),
    commodity_id          BIGINT NOT NULL REFERENCES core.commodity(id),
    trade_value_usd       NUMERIC(20, 2) NOT NULL CHECK (trade_value_usd >= 0),
    net_weight            NUMERIC(20, 3) CHECK (net_weight >= 0),
    quantity              NUMERIC(20, 3) CHECK (quantity >= 0),
    active                BOOLEAN NOT NULL DEFAULT TRUE,
    created_at            TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_trade_record_active_natural
    ON core.trade_record(reporter_country_id, partner_country_id, year, flow, commodity_id, hs_version_code)
    WHERE active;
CREATE INDEX idx_trade_record_lookup ON core.trade_record(reporter_country_id, partner_country_id, year, flow);
CREATE INDEX idx_trade_record_commodity ON core.trade_record(commodity_id, year);
ALTER TABLE raw.raw_trade_record
    ADD CONSTRAINT fk_raw_trade_record_trade FOREIGN KEY (trade_record_id) REFERENCES core.trade_record(id);

CREATE TABLE analytics.computation_run (
    id                   BIGSERIAL PRIMARY KEY,
    status               VARCHAR(16) NOT NULL,
    methodology_version  VARCHAR(32) NOT NULL,
    started_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    completed_at         TIMESTAMPTZ,
    input_batches        TEXT,
    years_covered        TEXT,
    chapter_count        INT NOT NULL DEFAULT 0,
    latest_year          INT,
    notes                TEXT
);

CREATE TABLE analytics.annual_trade_summary (
    id                  BIGSERIAL PRIMARY KEY,
    run_id              BIGINT NOT NULL REFERENCES analytics.computation_run(id) ON DELETE CASCADE,
    reporter_country_id BIGINT NOT NULL REFERENCES core.country(id),
    partner_country_id  BIGINT NOT NULL REFERENCES core.country(id),
    commodity_id        BIGINT NOT NULL REFERENCES core.commodity(id),
    year                INT NOT NULL,
    flow                VARCHAR(10) NOT NULL,
    trade_value_usd     NUMERIC(20, 2) NOT NULL,
    net_weight          NUMERIC(20, 3),
    quantity            NUMERIC(20, 3),
    record_count        INT NOT NULL
);
CREATE INDEX idx_annual_summary_lookup ON analytics.annual_trade_summary(run_id, reporter_country_id, partner_country_id, year);

CREATE TABLE analytics.market_share (
    id                  BIGSERIAL PRIMARY KEY,
    run_id              BIGINT NOT NULL REFERENCES analytics.computation_run(id) ON DELETE CASCADE,
    year                INT NOT NULL,
    commodity_id        BIGINT NOT NULL REFERENCES core.commodity(id),
    partner_country_id  BIGINT NOT NULL REFERENCES core.country(id),
    import_value_usd    NUMERIC(20, 2) NOT NULL,
    share_pct           NUMERIC(12, 6) NOT NULL,
    supplier_rank       INT NOT NULL
);
CREATE INDEX idx_market_share_lookup ON analytics.market_share(run_id, year, commodity_id, supplier_rank);

CREATE TABLE analytics.supplier_concentration (
    id                         BIGSERIAL PRIMARY KEY,
    run_id                     BIGINT NOT NULL REFERENCES analytics.computation_run(id) ON DELETE CASCADE,
    year                       INT NOT NULL,
    commodity_id               BIGINT NOT NULL REFERENCES core.commodity(id),
    world_value_usd            NUMERIC(20, 2),
    partners_sum_usd           NUMERIC(20, 2) NOT NULL,
    coverage_ratio             NUMERIC(9, 4),
    completeness               VARCHAR(16) NOT NULL,
    supplier_count             INT NOT NULL,
    hhi                        NUMERIC(10, 2),
    cr3_pct                    NUMERIC(10, 4),
    top_supplier_country_id    BIGINT REFERENCES core.country(id),
    top_supplier_share_pct     NUMERIC(10, 4),
    imports_from_india_usd     NUMERIC(20, 2),
    india_share_pct            NUMERIC(10, 4),
    india_rank                 INT,
    demand_cagr_pct            NUMERIC(12, 4),
    latest_yoy_pct             NUMERIC(12, 4),
    volatility_pct             NUMERIC(12, 4),
    india_share_change_pp      NUMERIC(12, 4),
    india_import_cagr_pct      NUMERIC(12, 4),
    demand_band                VARCHAR(16),
    UNIQUE (run_id, year, commodity_id)
);

CREATE TABLE intelligence.market_opportunity (
    id                      BIGSERIAL PRIMARY KEY,
    run_id                  BIGINT NOT NULL REFERENCES analytics.computation_run(id) ON DELETE CASCADE,
    year                    INT NOT NULL,
    commodity_id            BIGINT NOT NULL REFERENCES core.commodity(id),
    rank                    INT NOT NULL,
    opportunity_score       NUMERIC(6, 2) NOT NULL,
    signal                  VARCHAR(16) NOT NULL,
    demand_size_score       NUMERIC(6, 2) NOT NULL,
    demand_growth_score     NUMERIC(6, 2) NOT NULL,
    india_momentum_score    NUMERIC(6, 2) NOT NULL,
    headroom_score          NUMERIC(6, 2) NOT NULL,
    explanation             TEXT NOT NULL,
    UNIQUE (run_id, year, commodity_id)
);

CREATE TABLE intelligence.risk_assessment (
    id            BIGSERIAL PRIMARY KEY,
    run_id        BIGINT NOT NULL REFERENCES analytics.computation_run(id) ON DELETE CASCADE,
    year          INT NOT NULL,
    commodity_id  BIGINT NOT NULL REFERENCES core.commodity(id),
    risk_type     VARCHAR(40) NOT NULL,
    band          VARCHAR(16) NOT NULL,
    metric_value  NUMERIC(14, 4),
    description   TEXT NOT NULL
);

CREATE TABLE intelligence.intelligence_report (
    id             BIGSERIAL PRIMARY KEY,
    run_id         BIGINT NOT NULL REFERENCES analytics.computation_run(id) ON DELETE CASCADE,
    year           INT NOT NULL,
    commodity_id   BIGINT NOT NULL REFERENCES core.commodity(id),
    title          TEXT NOT NULL,
    sections_json  JSONB NOT NULL,
    generated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (run_id, year, commodity_id)
);

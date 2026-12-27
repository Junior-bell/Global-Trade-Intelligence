-- Phase 1: official Comtrade reference snapshots and entries.
-- Reference files are immutable source snapshots; entries preserve the exact
-- external codes and official fields shipped by UN Comtrade.

CREATE TABLE core.reference_snapshot (
    id                BIGSERIAL PRIMARY KEY,
    reference_type    VARCHAR(16) NOT NULL CHECK (reference_type IN ('REPORTER', 'PARTNER')),
    source_name       TEXT NOT NULL,
    source_url        TEXT,
    original_filename TEXT NOT NULL,
    content_type      TEXT,
    size_bytes        BIGINT NOT NULL CHECK (size_bytes >= 0),
    checksum_sha256   VARCHAR(64) NOT NULL CHECK (checksum_sha256 ~ '^[0-9a-f]{64}$'),
    entry_count       INT NOT NULL CHECK (entry_count >= 0),
    notes             TEXT,
    retrieved_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (reference_type, checksum_sha256)
);

-- Source JSON -> column mapping for reporters.json:
-- id -> source_entry_id, reporterCode -> reporter_code, text -> official_text,
-- reporterDesc -> official_description, reporterNote -> official_note,
-- reporterCodeIsoAlpha2/3 -> iso_alpha2/3,
-- entryEffectiveDate/entryExpiredDate -> effective_date/expiry_date, isGroup -> is_group.
CREATE TABLE core.reporter_reference (
    id                   BIGSERIAL PRIMARY KEY,
    snapshot_id          BIGINT NOT NULL REFERENCES core.reference_snapshot(id),
    source_entry_id      INT NOT NULL,
    reporter_code        VARCHAR(16) NOT NULL,
    official_text        TEXT NOT NULL,
    official_description TEXT NOT NULL,
    official_note        TEXT,
    iso_alpha2           TEXT,
    iso_alpha3           TEXT NOT NULL,
    effective_date       DATE NOT NULL,
    expiry_date          DATE,
    is_group             BOOLEAN NOT NULL,
    CHECK (expiry_date IS NULL OR expiry_date >= effective_date),
    UNIQUE (snapshot_id, reporter_code),
    UNIQUE (snapshot_id, source_entry_id)
);

-- Source JSON -> column mapping for partnerAreas.json:
-- id -> source_entry_id, PartnerCode -> partner_code, text -> official_text,
-- PartnerDesc -> official_description, partnerNote -> official_note,
-- PartnerCodeIsoAlpha2/3 -> iso_alpha2/3,
-- entryEffectiveDate/entryExpiredDate -> effective_date/expiry_date, isGroup -> is_group.
CREATE TABLE core.partner_reference (
    id                   BIGSERIAL PRIMARY KEY,
    snapshot_id          BIGINT NOT NULL REFERENCES core.reference_snapshot(id),
    source_entry_id      INT NOT NULL,
    partner_code         VARCHAR(16) NOT NULL,
    official_text        TEXT NOT NULL,
    official_description TEXT NOT NULL,
    official_note        TEXT,
    iso_alpha2           TEXT,
    iso_alpha3           TEXT NOT NULL,
    effective_date       DATE NOT NULL,
    expiry_date          DATE,
    is_group             BOOLEAN NOT NULL,
    CHECK (expiry_date IS NULL OR expiry_date >= effective_date),
    UNIQUE (snapshot_id, partner_code),
    UNIQUE (snapshot_id, source_entry_id)
);

CREATE INDEX idx_reporter_reference_code ON core.reporter_reference(reporter_code);
CREATE INDEX idx_partner_reference_code ON core.partner_reference(partner_code);

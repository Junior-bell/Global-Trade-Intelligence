# Global Trade Intelligence — Phase 3 Design Handoff

_Last updated: 2026-12-27_

This README is the working handoff for the next session. It records what is implemented, what was accepted in the Phase 2 review, the approved Phase 3 direction, the five-point addendum, and what remains to be built.

## Current status

| Area | Status |
|---|---|
| Foundation and schema | Implemented |
| Phase 1 reference resolution | Implemented for reporter and partner references |
| Phase 2 Comtrade JSON adapter | Accepted; 20 test classes, 78 tests passing |
| Phase 3 normalization and HS2 aggregation | Design conditionally approved; addendum delivered; **not implemented** |
| Database persistence and migrations | Not started |
| Streaming Comtrade parser | Designed, not implemented |
| Dashboard and intelligence layer | Not started |

No commits have been made. The repository also still contains prior uncommitted work and research artifacts; see `git status` before editing.

## What is already implemented

### Phase 1 — reference resolution

Key files:

- `backend/src/main/java/com/gtie/reference/`
- `backend/src/main/resources/db/migration/V3__hs_master_and_commodities.sql`
- `backend/src/main/resources/db/migration/V4__reference_data.sql`

`ReporterReferenceResolver.resolveForYear(code, year)` and `PartnerReferenceResolver.resolveForYear(code, year)` return a fail-closed `ReferenceResolution` containing:

- `snapshotId`
- `snapshotChecksumSha256`
- resolved `countryId` and `countryIso3`, or `issueCode`
- matched `ReferenceEntry` with `sourceEntryId`, official text, ISO codes, and validity dates

This is sufficient for Phase 3 provenance. No Phase 1 change is required for reporter/partner snapshot identifiers or checksums. Phase 3 should additionally fail closed with `REFERENCE_SNAPSHOT_CHANGED_DURING_RUN` if one run observes different reporter or partner snapshot IDs/checksums across rows.

A quantity-unit reference snapshot is **not yet part of Phase 1**. It is a small prerequisite for Phase 3 (see below).

### Phase 2 — Comtrade parser

Production files:

- `backend/src/main/java/com/gtie/comtrade/ComtradeJsonParser.java`
- `backend/src/main/java/com/gtie/comtrade/ComtradeRowParser.java`
- `backend/src/main/java/com/gtie/comtrade/ComtradeSourceRow.java`
- `backend/src/main/java/com/gtie/comtrade/ComtradePreviewResponse.java`

Tests and fixtures:

- `backend/src/test/java/com/gtie/comtrade/ComtradeJsonParserTest.java` (5 tests)
- `backend/src/test/java/com/gtie/comtrade/ComtradeJsonParserValidationTest.java` (9 tests)
- `backend/src/test/java/com/gtie/comtrade/ComtradeJsonRawFidelityTest.java` (3 tests, added during follow-up review)
- `backend/src/test/resources/comtrade/` — byte-identical official fixtures

Test command from `backend`:

```powershell
mvn -q test
```

Last observed result: **20 classes, 78 tests, 0 failures, 0 errors, 0 skipped**.

### Phase 2 follow-up review conclusions

- The parser implements one exact preview schema: 4 envelope fields plus 47 row fields.
- Strict parsing is retained: unknown fields, missing fields, duplicate fields, wrong types, malformed JSON, and count mismatches are rejected.
- Comtrade error responses with nonblank `error` remain distinct from malformed successful responses.
- Raw JSON fidelity was tested with literal supplementary Unicode, escaped surrogate pairs, escaped quotes/backslashes/control characters, CRLF/tab/indent whitespace, multi-row boundaries, and nested error `details`. No parser defect was found.
- The fixed 47-field requirement is appropriate for the one captured goods preview schema, but is not treated as universal across Comtrade products.
- Schema evolution should use an explicit versioned schema registry with payload fingerprints and unsupported-schema diagnostics; unknown fields must never be silently accepted.
- The whole-response parser is safe for previews/tests but not full-dataset ingestion.

### Measured parser memory

Scratch probe on repeated official rows (not part of production or tests):

| Rows | Input bytes | Retained response heap | Bytes/row |
|---:|---:|---:|---:|
| 500 | 449,892 | 637,704 | 1,275 |
| 5,000 | 4,498,390 | 5,460,680 | 1,092 |
| 20,000 | 17,993,381 | 22,368,976 | 1,118 |
| 50,000 | 44,983,361 | 58,005,056 | 1,160 |
| 100,000 | 89,966,662 | 116,094,688 | 1,161 |

At ~1.16 KB retained per row, a 527,546-row dataset implies roughly **612 MB retained model memory**, plus roughly **475 MB** for the decoded source string, before accounting for richer fields or UTF-16 strings. Peak memory is estimated at **1.6 GB or more**, potentially **over 2.5 GB** with populated text fields. A separate streaming parser API is required before full-dataset ingestion.

## Phase 3 — approved design direction

Phase 3 is pure in-memory Java. It must not add database persistence, migrations, or endpoint changes.

### Architecture

1. **Inputs**
   - Phase 2 `ComtradePreviewResponse` (and later a streaming row source)
   - validated dataset metadata profile
   - explicit Phase 3 policy bundle
   - reporter/partner reference resolver port
   - official quantity-unit reference snapshot
   - response coverage evidence

2. **Source-row validation and classification**
   - validate dataset identity, product/frequency, flow, classification, period, dimensions, command-code shape, and granularity
   - resolve reporter and partner through Phase 1
   - produce one deterministic `SourceRowOutcome` per source row

3. **Eligible-leaf processing**
   - only eligible HS6 leaves enter duplicate/conflict resolution
   - published HS2, HS4, and TOTAL rows are retained for statistics/reconciliation only

4. **HS2 aggregation**
   - accepted canonical HS6 leaves group by reporter country, partner country, year, flow, HS version, and HS2 prefix
   - scope-agnostic across all HS2 chapters, with an optional curated-chapter filter applied at the output boundary

5. **Output**
   - deterministic `Hs2Group` records with provenance
   - independent source-row stats, group stats, and reconciliation diagnostics
   - explicit invariants reconciling accepted rows, groups, and provenance

### Policy bundle

Overall policy: `GOODS_HS2_POLICY_V1`, with versioned subpolicies carried in results:

- `DIMENSION_POLICY_V1`
- `DATASET_VALUATION_POLICY_V1`
- `MEASUREMENT_POLICY_V1`
- `OBSERVATION_IDENTITY_POLICY_V1`
- `ROUNDING_POLICY_V1`
- `AGGREGATE_RECONCILIATION_POLICY_V1`

### Eligibility and dimensions

Accept only:

- `typeCode == "C"`, `freqCode == "A"`
- flows `X` (export) and `M` (import)
- default dimensions: `customsCode == "C00"`, `motCode == 0`, `mosCode == "0"`, `partner2Code == 0`
- classification search `HS`; valid `H5` / `H6` mapping with `isOriginalClassification == true`
- annual period values matching the profile:
  - `refMonth == 52`
  - `period == String.valueOf(refYear)`
  - `refPeriodId == refYear * 10000L + 101L`
- command-code shapes: `TOTAL`, 2-digit HS2, 4-digit HS4, or exactly 6-digit numeric HS6
- HS6 leaf candidates require `isReported == true` and `isAggregate == false`

Period validation happens **before** constructing `ObservationIdentity`. Malformed periods are excluded and cannot split one observation into separate identity keys.

World partner (`0` / `W00`) is used to identify World/TOTAL aggregates but is excluded from country-pair HS2 leaf groups.

### Dataset metadata profile and USD valuation

A validated dataset metadata profile is mandatory. It includes:

- `datasetCode`, reporter, period/year, type/frequency, classification/search code, original-classification flag, trade system
- `currency`, flow-specific conversion factors, and reported export/import valuations
- publication date and first/last released dates
- official `datasetChecksum` and `totalRecords`
- SHA-256 checksums of the exact metadata and availability response bytes

USD labeling is evidence-based:

- `UsdConversionStatus` is derived by the validator, never accepted as a manual approval flag.
- Official metadata identity must match exactly and unambiguously.
- Currency must be valid ISO 4217.
- Relevant flow factor (`exportConvFactor` for `X`, `importConvFactor` for `M`) must be finite, positive, and preserved verbatim.
- For USD-native data: `currency == USD` and factor numerically `1`.
- For non-USD data: valid positive flow-specific conversion factor under the captured UN Comtrade publication-notes contract.
- Missing/invalid factor, conflicting notes, or unsupported contract → `UNVERIFIED`.
- Flow valuation remains a separate approval gate: exports require `FOB`; imports require `CIF` for canonical USD labeling in v1.

Phase 3 does not apply conversion factors. It aggregates reported `primaryValue` exactly. `valueUsd` is populated only when both USD-conversion evidence and flow-valuation approval hold; otherwise it is `null` with an explicit status. Original currency and conversion factor are always preserved. The official India 2022 metadata has `currency=INR`, factor `0.0127233`, export `FOB`, import `CIF`, `datasetCode=20699202201202100`.

### Scope and aggregation

- Keep the analytical engine independent of product chapter selection.
- Scope-agnostic core produces all HS2 chapters present in the data.
- Optional curated-20 filter is applied at the output boundary.
- The official 500-row fixture covers chapters `03`–`25`; curated chapters in `V3` are disjoint, so a default curated filter would yield zero groups.
- Exact decimal `BigDecimal` sums only; no per-row rounding.
- USD canonical value: exact sum, then 2-decimal `HALF_UP`.
- Physical measures: exact sum retained; canonical rounded value 3-decimal `HALF_UP` only when a canonical total exists.

### Measurement policy

- Trade value includes all valid eligible leaves regardless of quantity/weight estimation flags.
- Canonical `qty` / `altQty` only when every contributing row has a non-null value, a recognized positive unit code from the official quantity-unit snapshot, all rows share that unit, and no row is estimated.
- Estimated quantity values are preserved separately in per-unit buckets with counts.
- Mixed units, unavailable unit `-1`, missing values, or unknown codes make canonical quantity `null`; no conversion is performed.
- `netWgt` / `grossWgt` are handled similarly: canonical total only when all contributing rows are non-null and non-estimated; estimated and non-estimated sums/counts are separated.
- Partial non-estimated sums are named as subsets, never complete totals.
- All-zero physical measures preserve reported zeros. An all-zero group receives `ALL_ZERO_REPORTED_UNVERIFIED` and `verifiedPhysicalTotal = false`. The official 500-row fixture has `grossWgt = 0.0` for all 339 leaves.

### Quantity-unit reference prerequisite

`QuantityUnits.json` is an official reference file with 41 units. Examples:

- `4` = `m`, length in meters
- `8` = `kg`, weight in kilograms
- `9` = `1000u`, thousand items
- `7` = `l`, volume in liters
- `-1` = not available / not specified / no quantity

The current Phase 1 reference module supports only reporter/partner reference types and country resolution. Phase 3 needs a separate immutable, checksummed quantity-unit snapshot/catalog (not a reuse of `ReferenceResolution`). Positive codes are valid only if present in that snapshot; `-1` is recognized but unavailable; unknown positive codes produce `UNKNOWN_QUANTITY_UNIT`. The targeted `854430` row uses alternate unit code `4`, which resolves to meters—not kilograms.

### Duplicate and conflict policy

Observation identity is separate from measurement signature.

Identity fields:

- raw and resolved reporter and partner (`reporterCode`/`reporterCountryId`, `partnerCode`/`partnerCountryId`)
- `partner2Code`
- validated `refYear`, `refPeriodId`
- `flowCode`, `classificationCode`, `hsVersionCode`
- `cmdCode` (HS6)
- `customsCode`, `motCode`, `mosCode`, `typeCode`, `freqCode`

Measurement signature fields:

- `primaryValue`
- `qty`, `qtyUnitCode`, `isQtyEstimated`
- `altQty`, `altQtyUnitCode`, `isAltQtyEstimated`
- `netWgt`, `isNetWgtEstimated`
- `grossWgt`, `isGrossWgtEstimated`
- `cifvalue`, `fobvalue`
- `legacyEstimationFlag`

Rules:

- `BigDecimal` values compare with `compareTo`, not scale-sensitive `equals`.
- Null is compared as a state, distinct from a value.
- Descriptions, ISO labels, unit abbreviations, `aggrLevel`, and `isLeaf` are not conflict fields.
- Same identity + same signature → keep lowest source-row index as canonical, count others as exact duplicates.
- Same identity + different signature → exclude the entire identity key and report `CONFLICTING_OBSERVATIONS` with row indexes and differing signature fields.
- Published aggregates never participate in leaf duplicate/conflict resolution.

### HS2 grouping

Group key:

```text
(reporterCountryId, partnerCountryId, refYear, flowCode, hsVersionCode, hs2Code)
```

- Only accepted canonical HS6 leaves contribute.
- HS2017 and HS2022 never mix.
- Groups emitted in deterministic sorted order; provenance ordered by source row index.
- Raw JSON is not copied into provenance; use row index and `rawJsonSha256`.

### Published aggregate reconciliation

Published aggregates remain diagnostics only and never modify group values.

Dataset-level metadata (`totalRecords`, official dataset checksum) is distinct from response-level completeness. A response is not complete merely because `count == totalRecords`, and command-code ordering does not prove earlier chapters are complete. The official 500-row fixture is lexicographically sorted by `cmdCode` (first `03`, last `2506`, single reporter/partner/flow/year), but this is diagnostic only.

Response completeness requires explicit `ResponseCoverageEvidence` for the exact query:

- response kind (`DATA_PREVIEW`, `BULK_EXPORT`, `DATA_DELIVERY`, `OTHER`)
- query fingerprint
- authoritative query row count and/or coverage manifest checksum
- explicitly complete aggregate scopes

`responseCount == actualRows` proves envelope consistency, not completeness. Data Preview is partial by contract and defaults to unverified coverage. `COMPLETE` coverage is granted only by authoritative evidence for the exact scope; otherwise coverage is `PARTIAL_PREVIEW`, `UNKNOWN`, or `SCOPE_EXCLUSIONS`.

Reconciliation status with `difference = publishedPrimaryValue - visibleAcceptedLeafSum`:

| Coverage | Difference | Status |
|---|---|---|
| `COMPLETE` | `0` | `RECONCILED` |
| `COMPLETE` | `< 0` | `UNRECONCILED_DETAIL` |
| `COMPLETE` | `> 0` and `< 0.01` | `UNRECONCILED_DETAIL` (`SUBCENT_GAP`) |
| `COMPLETE` | `>= 0.01`, USD basis approved | `POSSIBLE_CONFIDENTIAL_SUPPRESSION` |
| `COMPLETE` | `>= 0.01`, USD basis unapproved | `UNRECONCILED_DETAIL` (`VALUATION_BASIS_UNCONFIRMED`) |
| partial/unknown | `>= 0` | `INCOMPLETE_PREVIEW` |
| partial/unknown | `< 0` | `UNRECONCILED_DETAIL` |
| scope exclusions | any | `UNRECONCILED_DETAIL` (`SCOPE_EXCLUSIONS_PRESENT`) |

The `0.01` threshold is the canonical USD output quantum, not a business materiality threshold. Every exact difference remains visible.

Because the raw official 500-row fixture has no authoritative scope coverage manifest, chapter `08` and chapter `25` positive gaps are `INCOMPLETE_PREVIEW` under the final policy. Testing `POSSIBLE_CONFIDENTIAL_SUPPRESSION` requires explicit complete-scope evidence or a synthetic complete response.

### Provenance scaling note

For the in-memory fixture implementation, `Hs2Group` may carry `List<GroupProvenance>` for convenience. This must not be the production persistence shape. Production will use a separate immutable provenance store keyed by run/group/source row; each group carries only a compact `ProvenanceSummary` such as contributing row count, ordered provenance digest SHA-256, and store reference. Raw JSON text is never copied into groups.

## Fixture evidence to preserve in tests

### 500-row official preview (`india_germany_2022_exports_HS_preview.json`)

- 500 rows, 449,892 bytes
- 339 HS6 reported leaves, 161 aggregates (23 HS2 + 138 HS4)
- spans chapters `03`–`25`; zero overlap with curated-20 chapters
- 23 HS2 groups with scope-agnostic core; 0 groups with curated-20 filter
- chapter `03`: leaf sum `57961895.931`, published HS2 `57961895.932`, difference `+0.001`
- chapter `08`: leaf sum `30589842.414`, published HS2 `30595372.673`, difference `+5530.259`; HS4 `0802` difference `+5530.258`
- chapter `25`: leaf sum `17309.897`, published HS2 `5813418.958`, difference `+5796109.061`; preview ends at `2506`
- all 339 leaves have `grossWgt = 0.0`
- one leaf has null `netWgt` (chapter 24)
- mixed leaf quantity units in chapters `06` and `24`; unit buckets include `8`, `7`, `5`, and unavailable `-1`

### Targeted `854430` fixture

- one reported HS6 leaf
- `primaryValue = 20162172.559`, `fobvalue = 20162172.559`
- `qty = 519249.998`, unit `8`, `isQtyEstimated = true`
- `altQty = 6547165.0`, unit `4` (meters), `isAltQtyEstimated = false`
- `netWgt = 519249.998`, `isNetWgtEstimated = true`
- `grossWgt = 0.0`, `isGrossWgtEstimated = false`
- expected result: one chapter-85 group; exact value `20162172.559`; `valueUsd = 20162172.56` with approved export-FOB basis; canonical `qty = null` with estimated quantity preserved; canonical `altQty = 6547165.000 m`; canonical `netWgt = null` with estimated net weight preserved; gross weight `0.000` preserved with all-zero unverified diagnostic

### World TOTAL fixture

- one `TOTAL` aggregate row for India/World, no leaves
- contributes zero groups
- partner `0`/World resolves through Phase 1 but is not treated as a country-pair leaf

## Next steps after this handoff

1. Review/addendum approval for Phase 3 implementation.
2. Add a small official quantity-unit reference snapshot/catalog (no Phase 1 country-resolver changes needed).
3. Implement Phase 3 as pure in-memory Java:
   - validated metadata profile and USD evidence evaluation
   - source-row validation/classification and period-first identity
   - Phase 1 reference resolution port and run-consistent snapshot checks
   - duplicate/conflict resolution
   - measurement aggregation and zero diagnostics
   - HS2 grouping, exact decimal math, deterministic provenance
   - response coverage evidence and reconciliation diagnostics
   - source/group statistics and invariants
4. Add fixture + synthetic adversarial tests; keep all existing 78 tests passing.
5. Later phases (not now): streaming parser API, persistence/migrations, separate provenance store, endpoints, dashboard.

## Guardrails

- Do not rewrite the accepted Phase 2 parser.
- Do not implement Phase 3 persistence, migrations, or endpoints until explicitly authorized.
- Do not treat `primaryValue` as USD without validated metadata evidence.
- Do not infer response completeness from row count, dataset `totalRecords`, or command-code ordering alone.
- Do not accept unknown positive quantity-unit codes or positive codes without snapshot validation.
- Do not convert reported currency/factors or physical units in Phase 3.
- Do not embed full raw JSON in analytical groups/provenance.

## Key commands

From `backend`:

```powershell
# Full test suite
mvn -q test

# Targeted Phase 2 tests
mvn -q -Dtest=com.gtie.comtrade.ComtradeJsonParserTest test
mvn -q -Dtest=com.gtie.comtrade.ComtradeJsonParserValidationTest test
mvn -q -Dtest=com.gtie.comtrade.ComtradeJsonRawFidelityTest test
```

Research artifacts and official capture files remain under `temp/comtrade-research/`.

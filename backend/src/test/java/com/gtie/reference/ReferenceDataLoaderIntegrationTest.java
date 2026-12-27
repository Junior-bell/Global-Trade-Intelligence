package com.gtie.reference;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReferenceDataLoaderIntegrationTest extends ReferenceIntegrationTestSupport {
    @Test
    void loadsOfficialSnapshotsWithExactChecksumsCountsAndStoredValues() {
        byte[] reporterBytes = OfficialReferenceFixtures.reportersBytes();
        byte[] partnerBytes = OfficialReferenceFixtures.partnersBytes();

        ReferenceLoadResult reporters = loadOfficialReporters();
        ReferenceLoadResult partners = loadOfficialPartners();

        assertTrue(reporters.newlyLoaded());
        assertEquals(ReferenceType.REPORTER, reporters.referenceType());
        assertEquals(OfficialReferenceFixtures.REPORTERS_SHA256, reporters.checksumSha256());
        assertEquals(256, reporters.entryCount());
        assertTrue(partners.newlyLoaded());
        assertEquals(ReferenceType.PARTNER, partners.referenceType());
        assertEquals(OfficialReferenceFixtures.PARTNERS_SHA256, partners.checksumSha256());
        assertEquals(310, partners.entryCount());

        assertSnapshot(reporters, "REPORTER", reporterBytes.length, OfficialReferenceFixtures.REPORTERS_SOURCE);
        assertSnapshot(partners, "PARTNER", partnerBytes.length, OfficialReferenceFixtures.PARTNERS_SOURCE);
        assertEquals(2L, snapshotCount());

        long reporterRows = jdbc.sql("SELECT COUNT(*) FROM core.reporter_reference WHERE snapshot_id = ?")
                .param(reporters.snapshotId()).query(Long.class).single();
        long partnerRows = jdbc.sql("SELECT COUNT(*) FROM core.partner_reference WHERE snapshot_id = ?")
                .param(partners.snapshotId()).query(Long.class).single();
        assertEquals(256L, reporterRows);
        assertEquals(310L, partnerRows);
        assertEquals(256L, jdbc.sql("""
                SELECT COUNT(DISTINCT reporter_code) FROM core.reporter_reference WHERE snapshot_id = ?
                """).param(reporters.snapshotId()).query(Long.class).single());
        assertEquals(310L, jdbc.sql("""
                SELECT COUNT(DISTINCT partner_code) FROM core.partner_reference WHERE snapshot_id = ?
                """).param(partners.snapshotId()).query(Long.class).single());
        assertEquals(3L, jdbc.sql("""
                SELECT COUNT(*) FROM core.reporter_reference WHERE snapshot_id = ? AND is_group
                """).param(reporters.snapshotId()).query(Long.class).single());
        assertEquals(1L, jdbc.sql("""
                SELECT COUNT(*) FROM core.partner_reference WHERE snapshot_id = ? AND is_group
                """).param(partners.snapshotId()).query(Long.class).single());

        assertEquals(223L, jdbc.sql("""
                SELECT COUNT(*) FROM core.reporter_reference
                WHERE snapshot_id = ? AND effective_date <= DATE '2022-01-01'
                  AND (expiry_date IS NULL OR expiry_date >= DATE '2022-12-31')
                """).param(reporters.snapshotId()).query(Long.class).single());
        assertEquals(274L, jdbc.sql("""
                SELECT COUNT(*) FROM core.partner_reference
                WHERE snapshot_id = ? AND effective_date <= DATE '2022-01-01'
                  AND (expiry_date IS NULL OR expiry_date >= DATE '2022-12-31')
                """).param(partners.snapshotId()).query(Long.class).single());

        assertEquals("date", columnType("core", "reporter_reference", "effective_date"));
        assertEquals("date", columnType("core", "reporter_reference", "expiry_date"));
        assertEquals("date", columnType("core", "partner_reference", "effective_date"));
        assertEquals("date", columnType("core", "partner_reference", "expiry_date"));

        ReferenceEntry india = repository.findReporter(reporters.snapshotId(), "699").orElseThrow();
        assertEquals(699, india.sourceEntryId());
        assertEquals("India", india.officialText());
        assertEquals("India", india.officialDescription());
        assertEquals("India", india.officialNote());
        assertEquals("IN", india.isoAlpha2());
        assertEquals("IND", india.isoAlpha3());
        assertEquals(LocalDate.of(1975, 1, 1), india.effectiveDate());
        assertNull(india.expiryDate());
        assertFalse(india.isGroup());

        ReferenceEntry oldIndia = repository.findReporter(reporters.snapshotId(), "356").orElseThrow();
        assertEquals(LocalDate.of(1900, 1, 1), oldIndia.effectiveDate());
        assertEquals(LocalDate.of(1974, 12, 31), oldIndia.expiryDate());
        assertEquals("India, excluding Sikkim", oldIndia.officialNote());

        ReferenceEntry frenchGuiana = repository.findReporter(reporters.snapshotId(), "254").orElseThrow();
        assertEquals(LocalDate.of(1996, 12, 31), frenchGuiana.expiryDate(),
                "expiry timestamp T23:59:00 must be stored as its calendar date");

        ReferenceEntry world = repository.findPartner(partners.snapshotId(), "0").orElseThrow();
        assertEquals(0, world.sourceEntryId());
        assertEquals("World", world.officialText());
        assertEquals("World", world.officialDescription());
        assertEquals("World", world.officialNote());
        assertNull(world.isoAlpha2());
        assertEquals("W00", world.isoAlpha3());
        assertEquals(LocalDate.of(1901, 1, 1), world.effectiveDate());
        assertNull(world.expiryDate());
        assertTrue(world.isGroup());

        ReferenceEntry special = repository.findPartner(partners.snapshotId(), "899").orElseThrow();
        assertEquals("_X ", special.isoAlpha3(), "ISO field must be preserved without trimming");
        assertNull(special.isoAlpha2());
        assertEquals("Areas, not elsewhere specified", special.officialNote());

        ReferenceEntry germany = repository.findPartner(partners.snapshotId(), "276").orElseThrow();
        assertEquals("Germany", germany.officialDescription());
        assertEquals("DE", germany.isoAlpha2());
        assertEquals("DEU", germany.isoAlpha3());
        assertEquals(LocalDate.of(1991, 1, 1), germany.effectiveDate());

        List<ReferenceEntry> franceAliases =
                repository.findOtherPartnersByIso3(partners.snapshotId(), "FRA", "250");
        assertEquals(1, franceAliases.size());
        assertEquals("251", franceAliases.get(0).externalCode());
        assertEquals("France", franceAliases.get(0).officialDescription());
    }

    @Test
    void reloadingTheSameOfficialFileIsIdempotent() {
        ReferenceLoadResult first = loadOfficialReporters();
        ReferenceLoadResult second = loadOfficialReporters();

        assertEquals(first.snapshotId(), second.snapshotId());
        assertTrue(first.newlyLoaded());
        assertFalse(second.newlyLoaded());
        assertEquals(256, second.entryCount());
        assertEquals(1L, snapshotCount());
        assertEquals(256L, jdbc.sql("SELECT COUNT(*) FROM core.reporter_reference")
                .query(Long.class).single());
    }

    @Test
    void rejectsWrongOrMalformedFilesWithoutCreatingSnapshots() {
        assertThrows(IllegalArgumentException.class, () -> loader.loadReporters(
                OfficialReferenceFixtures.partnersBytes(), OfficialReferenceFixtures.REPORTERS_SOURCE));
        assertThrows(IllegalArgumentException.class, () -> loader.loadPartners(
                OfficialReferenceFixtures.reportersBytes(), OfficialReferenceFixtures.PARTNERS_SOURCE));
        assertThrows(IllegalArgumentException.class, () -> loader.loadReporters(
                "{not json".getBytes(StandardCharsets.UTF_8), OfficialReferenceFixtures.REPORTERS_SOURCE));
        assertEquals(0L, snapshotCount());
    }

    private void assertSnapshot(ReferenceLoadResult result, String type, long sizeBytes,
                                ReferenceSource source) {
        Map<String, Object> row = jdbc.sql("""
                SELECT reference_type, source_name, source_url, original_filename, content_type,
                       size_bytes, checksum_sha256, entry_count, retrieved_at
                FROM core.reference_snapshot
                WHERE id = ?
                """).param(result.snapshotId()).query().singleRow();
        assertEquals(type, row.get("reference_type"));
        assertEquals(source.sourceName(), row.get("source_name"));
        assertEquals(source.sourceUrl(), row.get("source_url"));
        assertEquals(source.originalFilename(), row.get("original_filename"));
        assertEquals(source.contentType(), row.get("content_type"));
        assertEquals(sizeBytes, ((Number) row.get("size_bytes")).longValue());
        assertEquals(result.checksumSha256(), row.get("checksum_sha256"));
        assertEquals(result.entryCount(), ((Number) row.get("entry_count")).intValue());
        assertNotNull(row.get("retrieved_at"));
    }

    private String columnType(String schema, String table, String column) {
        return jdbc.sql("""
                SELECT data_type FROM information_schema.columns
                WHERE table_schema = ? AND table_name = ? AND column_name = ?
                """).params(schema, table, column).query(String.class).single();
    }
}

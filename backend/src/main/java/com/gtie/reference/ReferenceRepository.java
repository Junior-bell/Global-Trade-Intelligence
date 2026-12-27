package com.gtie.reference;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** PostgreSQL persistence and lookup queries for official reference snapshots. */
@Repository
public class ReferenceRepository {
    private final JdbcClient jdbc;

    public ReferenceRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record SnapshotInfo(long id, ReferenceType referenceType, String checksumSha256, int entryCount) {}
    public record CountryTarget(long id, String iso3) {}

    public Optional<SnapshotInfo> findLatestSnapshot(ReferenceType type) {
        return jdbc.sql("""
                SELECT id, reference_type, checksum_sha256, entry_count
                FROM core.reference_snapshot
                WHERE reference_type = ?
                ORDER BY id DESC
                LIMIT 1
                """)
                .param(type.name())
                .query((rs, n) -> mapSnapshot(rs))
                .optional();
    }

    public Optional<SnapshotInfo> findSnapshotByChecksum(ReferenceType type, String checksumSha256) {
        return jdbc.sql("""
                SELECT id, reference_type, checksum_sha256, entry_count
                FROM core.reference_snapshot
                WHERE reference_type = ? AND checksum_sha256 = ?
                """)
                .params(type.name(), checksumSha256)
                .query((rs, n) -> mapSnapshot(rs))
                .optional();
    }

    public long insertSnapshot(ReferenceType type, ReferenceSource source, String checksumSha256,
                               long sizeBytes, int entryCount) {
        return jdbc.sql("""
                INSERT INTO core.reference_snapshot(
                    reference_type, source_name, source_url, original_filename, content_type,
                    size_bytes, checksum_sha256, entry_count, notes)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING id
                """)
                .params(type.name(), source.sourceName(), source.sourceUrl(), source.originalFilename(),
                        source.contentType(), sizeBytes, checksumSha256, entryCount, source.notes())
                .query(Long.class)
                .single();
    }

    public void insertReporterEntry(long snapshotId, ReferenceEntry entry) {
        jdbc.sql("""
                INSERT INTO core.reporter_reference(
                    snapshot_id, source_entry_id, reporter_code, official_text, official_description,
                    official_note, iso_alpha2, iso_alpha3, effective_date, expiry_date, is_group)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)
                .params(snapshotId, entry.sourceEntryId(), entry.externalCode(), entry.officialText(),
                        entry.officialDescription(), entry.officialNote(), entry.isoAlpha2(), entry.isoAlpha3(),
                        entry.effectiveDate(), entry.expiryDate(), entry.isGroup())
                .update();
    }

    public void insertPartnerEntry(long snapshotId, ReferenceEntry entry) {
        jdbc.sql("""
                INSERT INTO core.partner_reference(
                    snapshot_id, source_entry_id, partner_code, official_text, official_description,
                    official_note, iso_alpha2, iso_alpha3, effective_date, expiry_date, is_group)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)
                .params(snapshotId, entry.sourceEntryId(), entry.externalCode(), entry.officialText(),
                        entry.officialDescription(), entry.officialNote(), entry.isoAlpha2(), entry.isoAlpha3(),
                        entry.effectiveDate(), entry.expiryDate(), entry.isGroup())
                .update();
    }

    public Optional<ReferenceEntry> findReporter(long snapshotId, String reporterCode) {
        return jdbc.sql("""
                SELECT source_entry_id, reporter_code AS external_code, official_text, official_description,
                       official_note, iso_alpha2, iso_alpha3, effective_date, expiry_date, is_group
                FROM core.reporter_reference
                WHERE snapshot_id = ? AND reporter_code = ?
                """)
                .params(snapshotId, reporterCode)
                .query((rs, n) -> mapEntry(rs))
                .optional();
    }

    public Optional<ReferenceEntry> findPartner(long snapshotId, String partnerCode) {
        return jdbc.sql("""
                SELECT source_entry_id, partner_code AS external_code, official_text, official_description,
                       official_note, iso_alpha2, iso_alpha3, effective_date, expiry_date, is_group
                FROM core.partner_reference
                WHERE snapshot_id = ? AND partner_code = ?
                """)
                .params(snapshotId, partnerCode)
                .query((rs, n) -> mapEntry(rs))
                .optional();
    }

    public List<ReferenceEntry> findOtherReportersByIso3(long snapshotId, String isoAlpha3, String excludingCode) {
        return jdbc.sql("""
                SELECT source_entry_id, reporter_code AS external_code, official_text, official_description,
                       official_note, iso_alpha2, iso_alpha3, effective_date, expiry_date, is_group
                FROM core.reporter_reference
                WHERE snapshot_id = ? AND iso_alpha3 = ? AND reporter_code <> ?
                ORDER BY reporter_code
                """)
                .params(snapshotId, isoAlpha3, excludingCode)
                .query((rs, n) -> mapEntry(rs))
                .list();
    }

    public List<ReferenceEntry> findOtherPartnersByIso3(long snapshotId, String isoAlpha3, String excludingCode) {
        return jdbc.sql("""
                SELECT source_entry_id, partner_code AS external_code, official_text, official_description,
                       official_note, iso_alpha2, iso_alpha3, effective_date, expiry_date, is_group
                FROM core.partner_reference
                WHERE snapshot_id = ? AND iso_alpha3 = ? AND partner_code <> ?
                ORDER BY partner_code
                """)
                .params(snapshotId, isoAlpha3, excludingCode)
                .query((rs, n) -> mapEntry(rs))
                .list();
    }

    public Optional<CountryTarget> findCountryByIso3(String isoAlpha3) {
        return jdbc.sql("""
                SELECT id, iso3 FROM core.country
                WHERE iso3 = ? AND NOT is_world
                """)
                .param(isoAlpha3)
                .query((rs, n) -> new CountryTarget(rs.getLong("id"), rs.getString("iso3")))
                .optional();
    }

    public Optional<Long> findWorldCountryId() {
        return jdbc.sql("""
                SELECT id FROM core.country
                WHERE iso3 = 'WLD' AND is_world
                """)
                .query(Long.class)
                .optional();
    }

    private static SnapshotInfo mapSnapshot(ResultSet rs) throws SQLException {
        return new SnapshotInfo(rs.getLong("id"), ReferenceType.valueOf(rs.getString("reference_type")),
                rs.getString("checksum_sha256"), rs.getInt("entry_count"));
    }

    private static ReferenceEntry mapEntry(ResultSet rs) throws SQLException {
        return new ReferenceEntry(
                rs.getInt("source_entry_id"),
                rs.getString("external_code"),
                rs.getString("official_text"),
                rs.getString("official_description"),
                rs.getString("official_note"),
                rs.getString("iso_alpha2"),
                rs.getString("iso_alpha3"),
                rs.getObject("effective_date", LocalDate.class),
                rs.getObject("expiry_date", LocalDate.class),
                rs.getBoolean("is_group"));
    }
}

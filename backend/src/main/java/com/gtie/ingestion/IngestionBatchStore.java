package com.gtie.ingestion;

import com.gtie.ingestion.CsvTradeParser.ParsedRow;
import com.gtie.ingestion.IngestionService.ImportMetadata;
import com.gtie.ingestion.TradeCsvValidator.Issue;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.OffsetDateTime;
import java.util.Optional;

/** Raw-schema SQL operations for ingestion. Transaction boundaries are owned by IngestionService. */
final class IngestionBatchStore {
    private final JdbcClient jdbc;

    IngestionBatchStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Long> findBatchIdByChecksum(String sha256) {
        return jdbc.sql("SELECT id FROM raw.import_batch WHERE checksum_sha256 = ?")
                .param(sha256).query(Long.class).optional();
    }

    long insertBatch(ImportMetadata meta, String sha256, int totalRows, String status,
                     String errorMessage, OffsetDateTime completedAt) {
        return jdbc.sql("""
                INSERT INTO raw.import_batch(
                    source_name, source_url, hs_version, original_filename, checksum_sha256,
                    storage_path, status, total_rows, notes, error_message, completed_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING id
                """)
                .params(meta.sourceName(), meta.sourceUrl(), meta.hsVersion(), meta.originalFilename(),
                        sha256, meta.storagePath(), status, totalRows, meta.notes(), errorMessage, completedAt)
                .query(Long.class).single();
    }

    long insertSourceFile(long batchId, ImportMetadata meta, String sha256, long sizeBytes) {
        return jdbc.sql("""
                INSERT INTO raw.source_file(
                    batch_id, filename, content_type, size_bytes, sha256, storage_path, source_name, source_url)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING id
                """)
                .params(batchId, meta.originalFilename(), meta.contentType(), sizeBytes, sha256,
                        meta.storagePath(), meta.sourceName(), meta.sourceUrl())
                .query(Long.class).single();
    }

    long insertRawRecord(long batchId, long sourceFileId, ParsedRow row) {
        return jdbc.sql("""
                INSERT INTO raw.raw_trade_record(
                    batch_id, source_file_id, row_number, reporter_raw, partner_raw, year_raw, flow_raw,
                    hs_code_raw, trade_value_raw, net_weight_raw, quantity_raw, raw_json, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), 'PENDING')
                RETURNING id
                """)
                .params(batchId, sourceFileId, row.rowNumber(), row.reporter(), row.partner(), row.year(),
                        row.flow(), row.hsCode(), row.tradeValue(), row.netWeight(), row.quantity(), row.rawJson())
                .query(Long.class).single();
    }

    void insertIssue(long batchId, long rawRecordId, int rowNumber, Issue issue) {
        jdbc.sql("""
                INSERT INTO raw.validation_issue(
                    batch_id, raw_record_id, row_number, field, code, message, severity)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """)
                .params(batchId, rawRecordId, rowNumber, issue.field(), issue.code(), issue.message(), issue.severity())
                .update();
    }

    void updateRawOutcome(long batchId, long rawRecordId, String status, String issueSummary) {
        int updated = jdbc.sql("""
                UPDATE raw.raw_trade_record SET status = ?, issue_summary = ?
                WHERE id = ? AND batch_id = ?
                """)
                .params(status, issueSummary, rawRecordId, batchId).update();
        if (updated != 1) throw new IllegalStateException("Raw trade record not found: " + rawRecordId);
    }

    void completeBatch(long batchId, int totalRows, int acceptedRows, int rejectedRows, int duplicateRows) {
        int updated = jdbc.sql("""
                UPDATE raw.import_batch
                SET status = 'COMPLETED', total_rows = ?, accepted_rows = ?, rejected_rows = ?,
                    duplicate_rows = ?, completed_at = now(), error_message = NULL
                WHERE id = ?
                """)
                .params(totalRows, acceptedRows, rejectedRows, duplicateRows, batchId).update();
        if (updated != 1) throw new IllegalStateException("Import batch not found: " + batchId);
    }

    /** Removes core rows created by a failed batch and preserves raw audit rows as ABORTED. */
    void compensateFailedBatch(long batchId, int rejectedRows, int duplicateRows, String errorMessage) {
        jdbc.sql("UPDATE raw.raw_trade_record SET trade_record_id = NULL WHERE batch_id = ?")
                .param(batchId).update();
        jdbc.sql("DELETE FROM core.trade_record WHERE batch_id = ?").param(batchId).update();
        jdbc.sql("""
                UPDATE raw.raw_trade_record SET status = 'ABORTED'
                WHERE batch_id = ? AND status IN ('PENDING', 'INSERTED')
                """).param(batchId).update();
        int updated = jdbc.sql("""
                UPDATE raw.import_batch
                SET status = 'FAILED', accepted_rows = 0, rejected_rows = ?, duplicate_rows = ?,
                    error_message = ?, completed_at = now()
                WHERE id = ?
                """)
                .params(rejectedRows, duplicateRows, errorMessage, batchId).update();
        if (updated != 1) throw new IllegalStateException("Import batch not found: " + batchId);
    }
}

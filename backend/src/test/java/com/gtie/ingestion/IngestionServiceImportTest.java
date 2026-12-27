package com.gtie.ingestion;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class IngestionServiceImportTest extends IngestionServiceTestSupport {

    @Test
    void importsValidRowsAndPersistsBatchRawCoreAndSourceFile() throws Exception {
        String csv = HEADER + """
                IND,DEU,2025,X,85,1000,100,5
                IND,WLD,2024,M,84,2000.5,,10
                DEU,IND,2023,IMPORT,85,300.00,0,2
                """;

        IngestionService.ImportResult result = ingest(csv, "valid.csv");

        assertTrue(result.completed());
        assertEquals(IngestionService.BATCH_COMPLETED, result.status());
        assertTrue(result.batchId() > 0);
        assertEquals(3, result.totalRows());
        assertEquals(3, result.validRows());
        assertEquals(0, result.invalidRows());
        assertEquals(3, result.insertedRows());
        assertEquals(0, result.duplicateRows());
        assertNull(result.errorMessage());

        Map<String, Object> batch = batch(result.batchId());
        assertEquals("COMPLETED", batch.get("status"));
        assertEquals("SYNTHETIC_TEST", batch.get("source_name"));
        assertEquals("https://example.invalid/valid.csv", batch.get("source_url"));
        assertEquals("HS2022", batch.get("hs_version"));
        assertEquals("valid.csv", batch.get("original_filename"));
        assertEquals("test://valid.csv", batch.get("storage_path"));
        assertEquals("synthetic service test", batch.get("notes"));
        assertEquals(3, ((Number) batch.get("total_rows")).intValue());
        assertEquals(3, ((Number) batch.get("accepted_rows")).intValue());
        assertEquals(0, ((Number) batch.get("rejected_rows")).intValue());
        assertEquals(0, ((Number) batch.get("duplicate_rows")).intValue());
        assertNotNull(batch.get("completed_at"));
        assertNull(batch.get("error_message"));
        String checksum = (String) batch.get("checksum_sha256");
        assertEquals(64, checksum.length());

        Map<String, Object> sourceFile = jdbc.sql("SELECT * FROM raw.source_file WHERE batch_id = ?")
                .param(result.batchId()).query().singleRow();
        assertEquals("valid.csv", sourceFile.get("filename"));
        assertEquals("text/csv", sourceFile.get("content_type"));
        assertEquals((long) csv.getBytes(StandardCharsets.UTF_8).length,
                ((Number) sourceFile.get("size_bytes")).longValue());
        assertEquals(checksum, sourceFile.get("sha256"));
        assertEquals("test://valid.csv", sourceFile.get("storage_path"));

        List<Map<String, Object>> raw = rawRecords(result.batchId());
        assertEquals(3, raw.size());
        for (int i = 0; i < raw.size(); i++) {
            assertEquals("INSERTED", raw.get(i).get("status"));
            assertEquals(i + 1, ((Number) raw.get(i).get("row_number")).intValue());
            assertNotNull(raw.get(i).get("trade_record_id"));
            assertNotNull(raw.get(i).get("raw_json"));
        }
        assertEquals("IND", raw.get(0).get("reporter_raw"));
        assertEquals("1000", raw.get(0).get("trade_value_raw"));
        assertEquals("WLD", raw.get(1).get("partner_raw"));
        assertEquals("", raw.get(1).get("net_weight_raw"));
        assertEquals("1000", jdbc.sql("""
                SELECT raw_json ->> 'trade_value_usd' FROM raw.raw_trade_record
                WHERE batch_id = ? AND row_number = 1
                """).param(result.batchId()).query(String.class).single());

        assertEquals(3L, countTradeRecords());
        assertEquals(3L, jdbc.sql("""
                SELECT COUNT(*) FROM core.trade_record c
                JOIN raw.raw_trade_record r ON r.id = c.raw_record_id AND r.trade_record_id = c.id
                WHERE c.batch_id = ?
                """).param(result.batchId()).query(Long.class).single());
        assertEquals(0L, issueCount(result.batchId()));
    }

    @Test
    void recordsInvalidRowsWithStructuredIssuesAndCompletesBatch() throws Exception {
        String csv = HEADER + """
                IND,DEU,2025,X,85,1000,,
                ZZZ,DEU,2025,X,85,1000,,
                IND,DEU,2020,X,85,1000,,
                IND,DEU,2025,X,99,1000,,
                IND,DEU,2025,X,85,-5,,
                IND,DEU,2025,X,85,not-a-number,,
                IND,CHN,2024,M,84,2000,,
                """;

        IngestionService.ImportResult result = ingest(csv, "invalid-rows.csv");

        assertTrue(result.completed());
        assertEquals(7, result.totalRows());
        assertEquals(2, result.validRows());
        assertEquals(5, result.invalidRows());
        assertEquals(2, result.insertedRows());
        assertEquals(0, result.duplicateRows());

        Map<String, Object> batch = batch(result.batchId());
        assertEquals("COMPLETED", batch.get("status"));
        assertEquals(7, ((Number) batch.get("total_rows")).intValue());
        assertEquals(2, ((Number) batch.get("accepted_rows")).intValue());
        assertEquals(5, ((Number) batch.get("rejected_rows")).intValue());
        assertEquals(0, ((Number) batch.get("duplicate_rows")).intValue());
        assertNull(batch.get("error_message"));

        List<Map<String, Object>> raw = rawRecords(result.batchId());
        assertEquals(7, raw.size());
        assertEquals("INSERTED", raw.get(0).get("status"));
        for (int i = 1; i <= 5; i++) {
            assertEquals("INVALID", raw.get(i).get("status"));
            assertNull(raw.get(i).get("trade_record_id"));
            assertNotNull(raw.get(i).get("issue_summary"));
        }
        assertEquals("INSERTED", raw.get(6).get("status"));
        assertEquals("ZZZ", raw.get(1).get("reporter_raw"));
        assertEquals("-5", raw.get(4).get("trade_value_raw"));
        assertEquals("not-a-number", raw.get(5).get("trade_value_raw"));
        assertEquals(5L, issueCount(result.batchId()));

        Map<String, Object> issue = jdbc.sql("""
                SELECT i.field, i.code, i.message, i.severity, i.row_number
                FROM raw.validation_issue i
                JOIN raw.raw_trade_record r ON r.id = i.raw_record_id
                WHERE i.batch_id = ? AND r.reporter_raw = 'ZZZ'
                """).param(result.batchId()).query().singleRow();
        assertEquals("reporter", issue.get("field"));
        assertEquals("UNKNOWN_COUNTRY", issue.get("code"));
        assertEquals("ERROR", issue.get("severity"));
        assertEquals("Unknown reporter country: ZZZ", issue.get("message"));
        assertEquals(2, ((Number) issue.get("row_number")).intValue());
        assertEquals(1L, jdbc.sql("""
                SELECT COUNT(*) FROM raw.validation_issue
                WHERE batch_id = ? AND field = 'trade_value_usd' AND code = 'NEGATIVE_VALUE'
                """).param(result.batchId()).query(Long.class).single());
        assertEquals(2L, countTradeRecords());
    }

    @Test
    void processesRowsAcrossMultipleRawStagingChunks() throws Exception {
        String row = "IND,DEU,2025,X,85,1000,,\n";
        int total = 101; // 100-row staging chunk plus one row in the next chunk.
        IngestionService.ImportResult result = ingest(HEADER + row.repeat(total), "chunk-boundary.csv");

        assertTrue(result.completed());
        assertEquals(total, result.totalRows());
        assertEquals(1, result.insertedRows());
        assertEquals(total - 1, result.duplicateRows());
        assertEquals(total, result.validRows());
        assertEquals(0, result.invalidRows());

        List<Map<String, Object>> raw = rawRecords(result.batchId());
        assertEquals(total, raw.size());
        assertEquals(1, ((Number) raw.get(0).get("row_number")).intValue());
        assertEquals("INSERTED", raw.get(0).get("status"));
        assertEquals(total, ((Number) raw.get(total - 1).get("row_number")).intValue());
        assertEquals("DUPLICATE", raw.get(total - 1).get("status"));
        assertEquals(total - 1, issueCount(result.batchId()));
        assertEquals(1L, countTradeRecords());
    }
}

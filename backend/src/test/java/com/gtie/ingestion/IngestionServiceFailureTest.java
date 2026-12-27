package com.gtie.ingestion;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class IngestionServiceFailureTest extends IngestionServiceTestSupport {

    @Test
    void rollsBackCoreRowsAndAbortsRawRowsWhenMidBatchPersistenceFails() throws Exception {
        String csv = HEADER + """
                IND,DEU,2020,X,85,1000,,
                IND,DEU,2025,X,85,1000,,
                IND,WLD,2024,M,84,1000000000000000000,,
                """;

        IngestionService.ImportResult result = ingest(csv, "overflow.csv");

        assertEquals(IngestionService.BATCH_FAILED, result.status());
        assertFalse(result.completed());
        assertEquals(3, result.totalRows());
        // Row 1 failed validation; row 2 was inserted then compensated; row 3 failed persistence.
        assertEquals(0, result.validRows());
        assertEquals(1, result.invalidRows());
        assertEquals(0, result.insertedRows());
        assertEquals(0, result.duplicateRows());
        assertNotNull(result.errorMessage());
        assertTrue(result.errorMessage().startsWith("Row 3 failed:"));
        assertTrue(result.errorMessage().contains("NUMERIC(20,2)"));

        Map<String, Object> batch = batch(result.batchId());
        assertEquals("FAILED", batch.get("status"));
        assertEquals(3, ((Number) batch.get("total_rows")).intValue());
        assertEquals(0, ((Number) batch.get("accepted_rows")).intValue());
        assertEquals(1, ((Number) batch.get("rejected_rows")).intValue());
        assertEquals(0, ((Number) batch.get("duplicate_rows")).intValue());
        assertEquals(result.errorMessage(), batch.get("error_message"));
        assertNotNull(batch.get("completed_at"));

        List<Map<String, Object>> raw = rawRecords(result.batchId());
        assertEquals(List.of("INVALID", "ABORTED", "ABORTED"),
                raw.stream().map(r -> r.get("status")).toList());
        for (Map<String, Object> record : raw) assertNull(record.get("trade_record_id"));
        assertEquals(1L, issueCount(result.batchId()));
        assertEquals(0L, countTradeRecords());
        assertEquals(1L, jdbc.sql("SELECT COUNT(*) FROM raw.source_file WHERE batch_id = ?")
                .param(result.batchId()).query(Long.class).single());
    }

    @Test
    void recordsParseFailureAsFailedBatchWithSourceFileButNoRowsOrIssues() throws Exception {
        String csv = "reporter,partner,year,flow,hs_code\nIND,DEU,2025,EXPORT,85\n";
        String expectedSha = sha256Hex(csv.getBytes(StandardCharsets.UTF_8));

        IngestionService.ImportResult result = ingest(csv, "missing-value.csv");

        assertEquals(IngestionService.BATCH_FAILED, result.status());
        assertFalse(result.completed());
        assertEquals(0, result.totalRows());
        assertEquals(0, result.validRows());
        assertEquals(0, result.invalidRows());
        assertEquals(0, result.insertedRows());
        assertEquals(0, result.duplicateRows());
        assertNotNull(result.errorMessage());
        assertTrue(result.errorMessage().startsWith("CSV parse failed: "));
        assertTrue(result.errorMessage().contains("tradeValue"));

        Map<String, Object> batch = batch(result.batchId());
        assertEquals("FAILED", batch.get("status"));
        assertEquals(expectedSha, batch.get("checksum_sha256"));
        assertEquals("missing-value.csv", batch.get("original_filename"));
        assertEquals(0, ((Number) batch.get("total_rows")).intValue());
        assertEquals(0, ((Number) batch.get("accepted_rows")).intValue());
        assertEquals(0, ((Number) batch.get("rejected_rows")).intValue());
        assertEquals(0, ((Number) batch.get("duplicate_rows")).intValue());
        assertEquals(result.errorMessage(), batch.get("error_message"));
        assertNotNull(batch.get("completed_at"));

        Map<String, Object> sourceFile = jdbc.sql("SELECT * FROM raw.source_file WHERE batch_id = ?")
                .param(result.batchId()).query().singleRow();
        assertEquals(expectedSha, sourceFile.get("sha256"));
        assertEquals((long) csv.getBytes(StandardCharsets.UTF_8).length,
                ((Number) sourceFile.get("size_bytes")).longValue());

        assertEquals(0, rawRecords(result.batchId()).size());
        assertEquals(0L, issueCount(result.batchId()));
        assertEquals(0L, countTradeRecords());
    }

    private static String sha256Hex(byte[] bytes) throws Exception {
        return java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}

package com.gtie.ingestion;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class IngestionServiceDuplicateTest extends IngestionServiceTestSupport {

    @Test
    void flagsWithinFileAndExistingCoreDuplicatesWithoutFailingBatch() throws Exception {
        String original = HEADER + "IND,DEU,2025,X,85,1000,,\n";
        IngestionService.ImportResult first = ingest(original, "original.csv");
        assertEquals(1, first.insertedRows());

        String csv = HEADER + """
                IND,DEU,2025,X,85,1000,,
                IND,CHN,2024,M,84,500,,
                IND,CHN,2024,M,84,600,,
                """;
        IngestionService.ImportResult result = ingest(csv, "duplicates.csv");

        assertTrue(result.completed());
        assertEquals(3, result.totalRows());
        assertEquals(3, result.validRows());
        assertEquals(0, result.invalidRows());
        assertEquals(1, result.insertedRows());
        assertEquals(2, result.duplicateRows());

        Map<String, Object> batch = batch(result.batchId());
        assertEquals("COMPLETED", batch.get("status"));
        assertEquals(1, ((Number) batch.get("accepted_rows")).intValue());
        assertEquals(0, ((Number) batch.get("rejected_rows")).intValue());
        assertEquals(2, ((Number) batch.get("duplicate_rows")).intValue());

        List<Map<String, Object>> raw = rawRecords(result.batchId());
        assertEquals(List.of("DUPLICATE", "INSERTED", "DUPLICATE"),
                raw.stream().map(r -> r.get("status")).toList());
        assertNull(raw.get(0).get("trade_record_id"));
        assertNotNull(raw.get(1).get("trade_record_id"));
        assertNull(raw.get(2).get("trade_record_id"));
        assertEquals("DUPLICATE_EXISTING", raw.get(0).get("issue_summary"));
        assertEquals("DUPLICATE_RECORD", raw.get(2).get("issue_summary"));

        List<Map<String, Object>> issues = jdbc.sql("""
                SELECT field, code, message, severity FROM raw.validation_issue
                WHERE batch_id = ? ORDER BY code
                """).param(result.batchId()).query().listOfRows();
        assertEquals(2, issues.size());
        assertEquals("DUPLICATE_EXISTING", issues.get(0).get("code"));
        assertEquals("WARNING", issues.get(0).get("severity"));
        assertEquals("DUPLICATE_RECORD", issues.get(1).get("code"));
        assertEquals("WARNING", issues.get(1).get("severity"));

        assertEquals(2L, countTradeRecords());
        assertEquals(1L, jdbc.sql("SELECT COUNT(*) FROM core.trade_record WHERE batch_id = ?")
                .param(first.batchId()).query(Long.class).single());
        assertEquals(1L, jdbc.sql("SELECT COUNT(*) FROM core.trade_record WHERE batch_id = ?")
                .param(result.batchId()).query(Long.class).single());
    }

    @Test
    void rejectsReuploadOfSameFileBySha256() throws Exception {
        String csv = HEADER + "IND,DEU,2025,X,85,1000,,\n";
        IngestionService.ImportResult first = ingest(csv, "first.csv");
        assertEquals(1L, batchCount());

        byte[] sameBytes = csv.getBytes(StandardCharsets.UTF_8);
        IngestionService.DuplicateImportException error = assertThrows(
                IngestionService.DuplicateImportException.class,
                () -> service.ingest(new ByteArrayInputStream(sameBytes), metadata("renamed.csv")));

        assertEquals(first.batchId(), error.existingBatchId());
        assertEquals(1L, batchCount());
        assertEquals(1L, countTradeRecords());
        assertEquals(1L, jdbc.sql("SELECT COUNT(*) FROM raw.raw_trade_record").query(Long.class).single());
    }
}

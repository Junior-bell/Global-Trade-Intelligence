package com.gtie.ingestion;

import org.springframework.beans.factory.annotation.Autowired;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** Shared helpers for synthetic IngestionService tests on embedded PostgreSQL. */
abstract class IngestionServiceTestSupport extends RepositoryTestSupport {
    static final String HEADER =
            "reporter,partner,year,flow,hs_code,trade_value_usd,net_weight,quantity\n";

    @Autowired protected IngestionService service;

    protected IngestionService.ImportMetadata metadata(String filename) {
        return new IngestionService.ImportMetadata(
                "SYNTHETIC_TEST", "https://example.invalid/" + filename, "HS2022",
                filename, "text/csv", "test://" + filename, "synthetic service test");
    }

    protected IngestionService.ImportResult ingest(String csv, String filename) throws IOException {
        byte[] bytes = csv.getBytes(StandardCharsets.UTF_8);
        return service.ingest(new ByteArrayInputStream(bytes), metadata(filename));
    }

    protected Map<String, Object> batch(long batchId) {
        return jdbc.sql("SELECT * FROM raw.import_batch WHERE id = ?")
                .param(batchId).query().singleRow();
    }

    protected List<Map<String, Object>> rawRecords(long batchId) {
        return jdbc.sql("SELECT * FROM raw.raw_trade_record WHERE batch_id = ? ORDER BY row_number")
                .param(batchId).query().listOfRows();
    }

    protected long issueCount(long batchId) {
        return jdbc.sql("SELECT COUNT(*) FROM raw.validation_issue WHERE batch_id = ?")
                .param(batchId).query(Long.class).single();
    }

    protected long batchCount() {
        return jdbc.sql("SELECT COUNT(*) FROM raw.import_batch").query(Long.class).single();
    }
}

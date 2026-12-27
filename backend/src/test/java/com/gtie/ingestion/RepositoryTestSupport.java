package com.gtie.ingestion;

import com.gtie.ingestion.TradeCsvValidator.CommodityRef;
import com.gtie.ingestion.TradeCsvValidator.ValidRow;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/** Embedded-PostgreSQL repository test support and synthetic raw-row fixtures. */
@SpringBootTest
@ActiveProfiles("local")
abstract class RepositoryTestSupport {
    @Autowired protected IngestionRepository repository;
    @Autowired protected JdbcClient jdbc;

    protected record RawFixture(long batchId, long sourceFileId, long rawRecordId) {}

    @BeforeEach
    void cleanIngestionTables() {
        jdbc.sql("UPDATE raw.raw_trade_record SET trade_record_id = NULL").update();
        jdbc.sql("DELETE FROM core.trade_record").update();
        jdbc.sql("DELETE FROM raw.validation_issue").update();
        jdbc.sql("DELETE FROM raw.raw_trade_record").update();
        jdbc.sql("DELETE FROM raw.source_file").update();
        jdbc.sql("DELETE FROM raw.import_batch").update();
    }

    protected RawFixture newRawFixture() {
        String sha = (UUID.randomUUID().toString() + UUID.randomUUID().toString()).replace("-", "");
        long batchId = jdbc.sql("""
                INSERT INTO raw.import_batch(source_name, hs_version, original_filename, checksum_sha256, storage_path, status, total_rows)
                VALUES ('SYNTHETIC_TEST', 'HS2022', 'synthetic.csv', ?, 'test://synthetic.csv', 'RUNNING', 1)
                RETURNING id
                """).param(sha).query(Long.class).single();
        long sourceFileId = jdbc.sql("""
                INSERT INTO raw.source_file(batch_id, filename, content_type, size_bytes, sha256, storage_path, source_name)
                VALUES (?, 'synthetic.csv', 'text/csv', 64, ?, 'test://synthetic.csv', 'SYNTHETIC_TEST')
                RETURNING id
                """).params(batchId, sha).query(Long.class).single();
        long rawRecordId = addRawRecord(batchId, sourceFileId, 1);
        return new RawFixture(batchId, sourceFileId, rawRecordId);
    }

    protected long addRawRecord(long batchId, long sourceFileId, int rowNumber) {
        return jdbc.sql("""
                INSERT INTO raw.raw_trade_record(batch_id, source_file_id, row_number, reporter_raw, partner_raw,
                    year_raw, flow_raw, hs_code_raw, trade_value_raw, status)
                VALUES (?, ?, ?, 'IND', 'DEU', '2025', 'X', '85', '100', 'PENDING')
                RETURNING id
                """).params(batchId, sourceFileId, rowNumber).query(Long.class).single();
    }

    protected ValidRow sampleRow() {
        return sampleRow(false, 2025, "EXPORT", "85", "HS2022",
                new BigDecimal("1234.56"), new BigDecimal("1200.5"), new BigDecimal("50"));
    }

    protected ValidRow sampleRow(boolean partnerWorld, int year, String flow, String commodityCode, String hsVersion,
                                 BigDecimal value, BigDecimal weight, BigDecimal quantity) {
        Map<String, CommodityRef> commodities = repository.commodityLookup();
        Map<String, Long> hsCodes = repository.hsCodeLookup();
        long partnerId = partnerWorld ? countryId("WLD") : countryId("DEU");
        return new ValidRow(countryId("IND"), partnerId, partnerWorld, year, flow, hsVersion,
                hsCodes.get(hsVersion + "|" + commodityCode), commodities.get(commodityCode).id(),
                value, weight, quantity);
    }

    protected long countryId(String iso3) {
        return repository.countries().stream().filter(c -> c.iso3().equals(iso3)).findFirst().orElseThrow().id();
    }

    protected long countTradeRecords() {
        return jdbc.sql("SELECT COUNT(*) FROM core.trade_record").query(Long.class).single();
    }
}

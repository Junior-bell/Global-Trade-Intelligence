package com.gtie.ingestion;

import com.gtie.ingestion.TradeCsvValidator.ValidRow;
import org.junit.jupiter.api.Test;
import org.springframework.dao.InvalidDataAccessApiUsageException;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class IngestionRepositoryPersistenceTest extends RepositoryTestSupport {

    @Test
    void detectsExistingRecordByActiveNaturalKey() {
        RawFixture raw = newRawFixture();
        ValidRow row = sampleRow();
        assertFalse(repository.existsInCore(row));

        Optional<Long> id = repository.persistTradeRecord(raw.batchId(), raw.rawRecordId(), row);
        assertTrue(id.isPresent());
        assertTrue(repository.existsInCore(row));

        // Each component of the natural key changes the result.
        assertFalse(repository.existsInCore(
                sampleRow(true, 2025, "EXPORT", "85", "HS2022", BigDecimal.TEN, null, null)));
        assertFalse(repository.existsInCore(
                sampleRow(false, 2024, "EXPORT", "85", "HS2022", BigDecimal.TEN, null, null)));
        assertFalse(repository.existsInCore(
                sampleRow(false, 2025, "IMPORT", "85", "HS2022", BigDecimal.TEN, null, null)));
        assertFalse(repository.existsInCore(
                sampleRow(false, 2025, "EXPORT", "84", "HS2022", BigDecimal.TEN, null, null)));
        assertFalse(repository.existsInCore(
                sampleRow(false, 2025, "EXPORT", "85", "HS2017", BigDecimal.TEN, null, null)));

        // The partial unique index and this check apply only to active rows.
        jdbc.sql("UPDATE core.trade_record SET active = FALSE WHERE id = ?").param(id.orElseThrow()).update();
        assertFalse(repository.existsInCore(row));
    }

    @Test
    void persistsValidatedRecordRespectingNumericScaleAndRawLink() {
        RawFixture raw = newRawFixture();
        ValidRow row = sampleRow(false, 2025, "EXPORT", "85", "HS2022",
                new BigDecimal("1234.567"), new BigDecimal("1200.5"), new BigDecimal("50.1234"));

        Optional<Long> inserted = repository.persistTradeRecord(raw.batchId(), raw.rawRecordId(), row);
        assertTrue(inserted.isPresent());
        long id = inserted.orElseThrow();

        Map<String, Object> saved = jdbc.sql("SELECT * FROM core.trade_record WHERE id = ?")
                .param(id).query().singleRow();
        assertEquals(raw.rawRecordId(), ((Number) saved.get("raw_record_id")).longValue());
        assertEquals(raw.batchId(), ((Number) saved.get("batch_id")).longValue());
        assertEquals(row.reporterId(), ((Number) saved.get("reporter_country_id")).longValue());
        assertEquals(row.partnerId(), ((Number) saved.get("partner_country_id")).longValue());
        assertEquals(Boolean.FALSE, saved.get("partner_is_world"));
        assertEquals(2025, ((Number) saved.get("year")).intValue());
        assertEquals("EXPORT", saved.get("flow"));
        assertEquals("HS2022", saved.get("hs_version_code"));
        assertEquals(row.hsCodeId(), ((Number) saved.get("hs_code_id")).longValue());
        assertEquals(row.commodityId(), ((Number) saved.get("commodity_id")).longValue());
        // NUMERIC(20,2)/(20,3): 1234.567 -> 1234.57, 1200.5 -> 1200.500, 50.1234 -> 50.123
        assertEquals(new BigDecimal("1234.57"), saved.get("trade_value_usd"));
        assertEquals(new BigDecimal("1200.500"), saved.get("net_weight"));
        assertEquals(new BigDecimal("50.123"), saved.get("quantity"));
        assertEquals(Boolean.TRUE, saved.get("active"));
        assertNotNull(saved.get("created_at"));

        Long linked = jdbc.sql("SELECT trade_record_id FROM raw.raw_trade_record WHERE id = ?")
                .param(raw.rawRecordId()).query(Long.class).single();
        assertEquals(id, linked);

        // Optional measures stay null and partner_is_world is persisted.
        RawFixture rawWorld = newRawFixture();
        ValidRow worldRow = sampleRow(true, 2024, "IMPORT", "84", "HS2022",
                new BigDecimal("99.999"), null, null);
        long worldId = repository.persistTradeRecord(rawWorld.batchId(), rawWorld.rawRecordId(), worldRow)
                .orElseThrow();
        Map<String, Object> savedWorld = jdbc.sql("""
                SELECT partner_is_world, net_weight, quantity, trade_value_usd
                FROM core.trade_record WHERE id = ?
                """).param(worldId).query().singleRow();
        assertEquals(Boolean.TRUE, savedWorld.get("partner_is_world"));
        assertNull(savedWorld.get("net_weight"));
        assertNull(savedWorld.get("quantity"));
        assertEquals(new BigDecimal("100.00"), savedWorld.get("trade_value_usd"));
    }

    @Test
    void rejectsValuesBeyondDatabaseNumericPrecisionBeforeInsert() {
        RawFixture raw = newRawFixture();
        ValidRow tooLarge = sampleRow(false, 2025, "EXPORT", "85", "HS2022",
                new BigDecimal("1000000000000000000"), new BigDecimal("1"), null);
        // Spring's @Repository exception translation wraps the pre-insert rejection.
        InvalidDataAccessApiUsageException error = assertThrows(InvalidDataAccessApiUsageException.class,
                () -> repository.persistTradeRecord(raw.batchId(), raw.rawRecordId(), tooLarge));
        assertTrue(error.getMessage().contains("NUMERIC(20,2)"));
        assertEquals(0L, countTradeRecords());
    }
}

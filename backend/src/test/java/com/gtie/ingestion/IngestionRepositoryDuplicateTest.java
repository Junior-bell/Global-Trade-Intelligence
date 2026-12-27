package com.gtie.ingestion;

import com.gtie.ingestion.TradeCsvValidator.ValidRow;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class IngestionRepositoryDuplicateTest extends RepositoryTestSupport {

    @Test
    void duplicatePersistenceReturnsEmptyAndRespectsActiveUniqueIndex() {
        RawFixture first = newRawFixture();
        ValidRow row = sampleRow();
        assertTrue(repository.persistTradeRecord(first.batchId(), first.rawRecordId(), row).isPresent());

        // Same raw record again conflicts on raw_record_id UNIQUE.
        assertTrue(repository.persistTradeRecord(first.batchId(), first.rawRecordId(), row).isEmpty());

        // Different raw record, same active natural key conflicts on the partial unique index.
        RawFixture second = newRawFixture();
        assertTrue(repository.persistTradeRecord(second.batchId(), second.rawRecordId(), row).isEmpty());
        assertEquals(1L, countTradeRecords());
        assertNull(jdbc.sql("SELECT trade_record_id FROM raw.raw_trade_record WHERE id = ?")
                .param(second.rawRecordId()).query().singleRow().get("trade_record_id"));

        // A distinct natural key inserts normally.
        ValidRow nextYear = sampleRow(false, 2024, "EXPORT", "85", "HS2022",
                new BigDecimal("50"), new BigDecimal("2"), null);
        assertTrue(repository.persistTradeRecord(second.batchId(), second.rawRecordId(), nextYear).isPresent());
        assertEquals(2L, countTradeRecords());

        // Inactivating the original frees its natural key under the partial unique index.
        long originalId = jdbc.sql("SELECT id FROM core.trade_record WHERE raw_record_id = ?")
                .param(first.rawRecordId()).query(Long.class).single();
        jdbc.sql("UPDATE core.trade_record SET active = FALSE WHERE id = ?").param(originalId).update();
        RawFixture third = newRawFixture();
        assertTrue(repository.persistTradeRecord(third.batchId(), third.rawRecordId(), row).isPresent());
        assertEquals(3L, countTradeRecords());
    }
}

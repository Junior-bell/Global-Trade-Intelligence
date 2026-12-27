package com.gtie.ingestion;

import com.gtie.ingestion.TradeCsvValidator.CommodityRef;
import com.gtie.ingestion.TradeCsvValidator.CountryRef;
import com.gtie.ingestion.TradeCsvValidator.ValidRow;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** PostgreSQL-backed lookups and persistence for the ingestion pipeline. */
@Repository
public class IngestionRepository {
    private static final BigDecimal MAX_TRADE_VALUE = new BigDecimal("999999999999999999.99");
    private static final BigDecimal MAX_MEASURE = new BigDecimal("99999999999999999.999");

    private final JdbcClient jdbc;

    public IngestionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record CountryRow(long id, String iso3, String m49Code, String name, boolean world) {}

    public record HsVersionRow(String code, String name, int effectiveFrom, Integer effectiveTo, String description) {}

    public List<CountryRow> countries() {
        return jdbc.sql("""
                SELECT id, iso3, m49_code, name, is_world
                FROM core.country
                ORDER BY iso3
                """)
                .query((rs, n) -> new CountryRow(rs.getLong("id"), rs.getString("iso3"),
                        rs.getString("m49_code"), rs.getString("name"), rs.getBoolean("is_world")))
                .list();
    }

    /**
     * Keys accepted by TradeCsvValidator: upper-case ISO3 and "NAME:<lower-case name>".
     * m49_code is intentionally not a key: UN Comtrade numeric source codes are not yet
     * verified against M49 codes, so numeric values must not silently map to ISO3.
     */
    public Map<String, CountryRef> countryLookup() {
        Map<String, CountryRef> lookup = new LinkedHashMap<>();
        for (CountryRow c : countries()) {
            CountryRef ref = new CountryRef(c.id(), c.iso3(), c.world());
            lookup.put(c.iso3().toUpperCase(Locale.ROOT), ref);
            lookup.put("NAME:" + c.name().trim().toLowerCase(Locale.ROOT), ref);
        }
        return lookup;
    }

    public List<HsVersionRow> hsVersions() {
        return jdbc.sql("""
                SELECT code, name, effective_from, effective_to, description
                FROM core.hs_version
                ORDER BY effective_from, code
                """)
                .query((rs, n) -> new HsVersionRow(rs.getString("code"), rs.getString("name"),
                        rs.getInt("effective_from"), rs.getObject("effective_to", Integer.class),
                        rs.getString("description")))
                .list();
    }

    /** Selected, active HS-2 chapters keyed by two-digit commodity code. */
    public Map<String, CommodityRef> commodityLookup() {
        Map<String, CommodityRef> lookup = new LinkedHashMap<>();
        jdbc.sql("SELECT id, code FROM core.commodity WHERE active ORDER BY code")
                .query((rs, n) -> new CommodityRef(rs.getLong("id"), rs.getString("code")))
                .list()
                .forEach(c -> lookup.put(c.code(), c));
        return lookup;
    }

    /** HS chapter ids keyed "versionCode|chapterCode", matching TradeCsvValidator's lookup. */
    public Map<String, Long> hsCodeLookup() {
        record HsCodeRow(long id, String key) {}
        List<HsCodeRow> rows = jdbc.sql("""
                SELECT h.id, h.version_code, h.code
                FROM core.hs_code h
                JOIN core.commodity c ON c.code = h.code AND c.active
                WHERE h.level = 2
                ORDER BY h.version_code, h.code
                """)
                .query((rs, n) -> new HsCodeRow(rs.getLong("id"),
                        rs.getString("version_code") + "|" + rs.getString("code")))
                .list();
        Map<String, Long> lookup = new LinkedHashMap<>();
        for (HsCodeRow row : rows) lookup.put(row.key(), row.id());
        return lookup;
    }

    public boolean existsInCore(ValidRow row) {
        return Boolean.TRUE.equals(jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM core.trade_record
                    WHERE active
                      AND reporter_country_id = ?
                      AND partner_country_id = ?
                      AND year = ?
                      AND flow = ?
                      AND commodity_id = ?
                      AND hs_version_code = ?
                )
                """)
                .params(row.reporterId(), row.partnerId(), row.year(), row.flow(),
                        row.commodityId(), row.hsVersion())
                .query(Boolean.class)
                .single());
    }

    /**
     * Inserts a validated core record and links the raw record in one transaction.
     * Returns empty when the active natural-key unique index or raw_record_id uniqueness conflicts.
     */
    @Transactional
    public Optional<Long> persistTradeRecord(long batchId, long rawRecordId, ValidRow row) {
        Optional<Long> inserted = jdbc.sql("""
                INSERT INTO core.trade_record (
                    raw_record_id, batch_id, reporter_country_id, partner_country_id, partner_is_world,
                    year, flow, hs_version_code, hs_code_id, commodity_id,
                    trade_value_usd, net_weight, quantity, active)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, TRUE)
                ON CONFLICT DO NOTHING
                RETURNING id
                """)
                .params(rawRecordId, batchId, row.reporterId(), row.partnerId(), row.partnerWorld(),
                        row.year(), row.flow(), row.hsVersion(), row.hsCodeId(), row.commodityId(),
                        normalizeTradeValue(row.tradeValue()), normalizeMeasure(row.netWeight()),
                        normalizeMeasure(row.quantity()))
                .query(Long.class)
                .optional();
        inserted.ifPresent(tradeRecordId -> {
            int updated = jdbc.sql("UPDATE raw.raw_trade_record SET trade_record_id = ? WHERE id = ?")
                    .params(tradeRecordId, rawRecordId)
                    .update();
            if (updated != 1) {
                throw new IllegalStateException("Raw trade record disappeared during persistence: " + rawRecordId);
            }
        });
        return inserted;
    }

    private static BigDecimal normalizeTradeValue(BigDecimal value) {
        if (value == null) throw new IllegalArgumentException("trade_value_usd is required");
        BigDecimal scaled = value.setScale(2, RoundingMode.HALF_UP);
        if (scaled.compareTo(MAX_TRADE_VALUE) > 0) {
            throw new IllegalArgumentException("trade_value_usd exceeds NUMERIC(20,2): " + value);
        }
        return scaled;
    }

    private static BigDecimal normalizeMeasure(BigDecimal value) {
        if (value == null) return null;
        BigDecimal scaled = value.setScale(3, RoundingMode.HALF_UP);
        if (scaled.compareTo(MAX_MEASURE) > 0) {
            throw new IllegalArgumentException("measure exceeds NUMERIC(20,3): " + value);
        }
        return scaled;
    }
}

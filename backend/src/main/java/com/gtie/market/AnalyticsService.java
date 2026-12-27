package com.gtie.market;

import com.gtie.common.AnalyticsMath;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.*;

@Service
public class AnalyticsService {
    private final JdbcClient jdbc;
    private final String methodologyVersion;

    public AnalyticsService(JdbcClient jdbc, @Value("${gtie.methodology-version:v0.1.0}") String methodologyVersion) {
        this.jdbc = jdbc;
        this.methodologyVersion = methodologyVersion;
    }

    public Map<String, Object> latestRun() {
        return jdbc.sql("SELECT * FROM analytics.computation_run WHERE status = 'COMPLETED' ORDER BY id DESC LIMIT 1")
                .query().listOfRows().stream().findFirst().orElse(null);
    }

    public Long latestRunId() {
        return jdbc.sql("SELECT id FROM analytics.computation_run WHERE status = 'COMPLETED' ORDER BY id DESC LIMIT 1")
                .query(Long.class).optional().orElse(null);
    }

    @Transactional
    public Map<String, Object> recompute() {
        OffsetDateTime started = OffsetDateTime.now();
        List<Long> batchIds = jdbc.sql("SELECT DISTINCT batch_id FROM core.trade_record WHERE active ORDER BY batch_id").query(Long.class).list();
        String batches = batchIds.isEmpty() ? "" : String.join(",", batchIds.stream().map(String::valueOf).toList());
        Long runId = jdbc.sql("INSERT INTO analytics.computation_run(status, methodology_version, started_at, input_batches) VALUES ('RUNNING', ?, ?, ?) RETURNING id")
                .params(methodologyVersion, started, batches).query(Long.class).single();

        // annual summary (all reporters/flows)
        jdbc.sql("""
                INSERT INTO analytics.annual_trade_summary(run_id, reporter_country_id, partner_country_id, commodity_id, year, flow, trade_value_usd, net_weight, quantity, record_count)
                SELECT ?, reporter_country_id, partner_country_id, commodity_id, year, flow, SUM(trade_value_usd), SUM(net_weight), SUM(quantity), COUNT(*)
                FROM core.trade_record WHERE active
                GROUP BY reporter_country_id, partner_country_id, commodity_id, year, flow
                """).param(runId).update();

        // Germany-reported imports: the market view for intelligence
        List<Map<String, Object>> rows = jdbc.sql("""
                SELECT t.commodity_id, c.code AS commodity_code, c.name AS commodity_name, t.year, p.iso3 AS partner_iso, t.trade_value_usd
                FROM core.trade_record t
                JOIN core.commodity c ON c.id = t.commodity_id
                JOIN core.country p ON p.id = t.partner_country_id
                WHERE t.active AND t.flow = 'IMPORT'
                  AND t.reporter_country_id = (SELECT id FROM core.country WHERE iso3 = 'DEU')
                ORDER BY t.commodity_id, t.year, t.trade_value_usd DESC
                """).query().listOfRows();

        Map<Long, ChapterAgg> chapters = new LinkedHashMap<>();
        for (Map<String, Object> r : rows) {
            long cid = ((Number) r.get("commodity_id")).longValue();
            ChapterAgg ch = chapters.computeIfAbsent(cid, k -> new ChapterAgg(cid, (String) r.get("commodity_code"), (String) r.get("commodity_name")));
            int year = ((Number) r.get("year")).intValue();
            ch.byYear.computeIfAbsent(year, k -> new LinkedHashMap<>()).put((String) r.get("partner_iso"), (BigDecimal) r.get("trade_value_usd"));
        }

        int latestYear = 0;
        for (ChapterAgg ch : chapters.values()) latestYear = Math.max(latestYear, ch.byYear.isEmpty() ? 0 : ch.byYear.lastKey());
        Map<Long, YearMetrics> latestMetrics = new LinkedHashMap<>();

        for (ChapterAgg ch : chapters.values()) {
            TreeMap<Integer, YearMetrics> metricsByYear = new TreeMap<>();
            TreeMap<Integer, Double> worldSeries = new TreeMap<>();
            TreeMap<Integer, Double> indiaSeries = new TreeMap<>();
            for (Map.Entry<Integer, Map<String, BigDecimal>> ye : ch.byYear.entrySet()) {
                YearMetrics m = computeYear(ch, ye.getKey(), ye.getValue());
                metricsByYear.put(ye.getKey(), m);
                if (m.world != null) worldSeries.put(ye.getKey(), m.world.doubleValue());
                indiaSeries.put(ye.getKey(), m.partners.getOrDefault("IND", BigDecimal.ZERO).doubleValue());
            }
            Double demandCagr = AnalyticsMath.cagr(worldSeries);
            Double indiaCagr = AnalyticsMath.cagr(indiaSeries);
            Double volatility = AnalyticsMath.volatilityPct(worldSeries);
            double firstIndiaShare = metricsByYear.firstEntry().getValue().indiaShare;
            for (YearMetrics m : metricsByYear.values()) {
                double shareChange = m.indiaShare - firstIndiaShare;
                m.indiaShareChange = shareChange;
                m.yoy = AnalyticsMath.yoyFor(worldSeries, m.year);
                m.volatility = volatility;
                insertMarketShares(runId, ch.id, m);
                jdbc.sql("""
                        INSERT INTO analytics.supplier_concentration(run_id, year, commodity_id, world_value_usd, partners_sum_usd, coverage_ratio, completeness, supplier_count,
                          hhi, cr3_pct, top_supplier_country_id, top_supplier_share_pct, imports_from_india_usd, india_share_pct, india_rank,
                          demand_cagr_pct, latest_yoy_pct, volatility_pct, india_share_change_pp, india_import_cagr_pct, demand_band)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, (SELECT id FROM core.country WHERE iso3 = ?), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """).params(runId, m.year, ch.id, m.world, m.partnersSum, AnalyticsMath.round(m.coverage, 4), m.completeness, m.supplierCount,
                        AnalyticsMath.round(m.hhi, 2), AnalyticsMath.round(m.cr3, 4), m.topIso, AnalyticsMath.round(m.topShare, 4),
                        m.partners.get("IND"), AnalyticsMath.round(m.indiaShare, 4), m.indiaRank == null ? null : m.indiaRank,
                        AnalyticsMath.round(demandCagr, 4), AnalyticsMath.round(m.yoy, 4),
                        AnalyticsMath.round(volatility, 4), AnalyticsMath.round(shareChange, 4), AnalyticsMath.round(indiaCagr, 4), demandBand(demandCagr))
                        .update();
                if (m.year == latestYear) latestMetrics.put(ch.id, m);
            }
        }

        // Opportunity ranking: only chapters whose latest-year partner coverage reconciles with World
        List<ChapterAgg> eligible = chapters.values().stream()
                .filter(ch -> latestMetrics.containsKey(ch.id) && "COMPLETE".equals(latestMetrics.get(ch.id).completeness)).toList();
        Map<Long, Double> demandCagrMap = new HashMap<>();
        for (ChapterAgg ch : eligible) {
            TreeMap<Integer, Double> ws = new TreeMap<>();
            ch.byYear.forEach((y, partners) -> { if (partners.get("WLD") != null) ws.put(y, partners.get("WLD").doubleValue()); });
            demandCagrMap.put(ch.id, AnalyticsMath.cagr(ws));
        }
        List<Double> popGrowth = pop(eligible, id -> demandCagrMap.get(id));
        List<Double> popSize = pop(eligible, id -> latestMetrics.get(id).world == null ? null : latestMetrics.get(id).world.doubleValue());
        List<Double> popShareChange = pop(eligible, id -> latestMetrics.get(id).indiaShareChange);
        List<Double> popIndiaCagr = pop(eligible, id -> {
            ChapterAgg ch = chapters.get(id);
            TreeMap<Integer, Double> is = new TreeMap<>();
            for (Map.Entry<Integer, Map<String, BigDecimal>> e : ch.byYear.entrySet()) is.put(e.getKey(), e.getValue().getOrDefault("IND", BigDecimal.ZERO).doubleValue());
            return AnalyticsMath.cagr(is);
        });
        List<Double> popHeadroom = pop(eligible, id -> latestMetrics.get(id).cr3 == null ? null : 100.0 - latestMetrics.get(id).cr3);
        record Opp(long cid, double score, String signal, double size, double growth, double india, double headroom, String explanation) {}
        List<Opp> opps = new ArrayList<>();
        for (ChapterAgg ch : eligible) {
            YearMetrics m = latestMetrics.get(ch.id);
            Double g = demandCagrMap.get(ch.id);
            TreeMap<Integer, Double> is = new TreeMap<>();
            for (Map.Entry<Integer, Map<String, BigDecimal>> e : ch.byYear.entrySet()) is.put(e.getKey(), e.getValue().getOrDefault("IND", BigDecimal.ZERO).doubleValue());
            Double ic = AnalyticsMath.cagr(is);
            double sizeScore = AnalyticsMath.percentile(m.world == null ? null : m.world.doubleValue(), popSize);
            double growthScore = AnalyticsMath.percentile(g, popGrowth);
            double scPct = AnalyticsMath.percentile(m.indiaShareChange, popShareChange);
            double icPct = AnalyticsMath.percentile(ic, popIndiaCagr);
            double indiaScore = (ic == null) ? scPct : (m.indiaShareChange == 0 && scPct == 0 ? icPct : (scPct + icPct) / 2.0);
            double headroomScore = AnalyticsMath.percentile(m.cr3 == null ? null : 100.0 - m.cr3, popHeadroom);
            double score = 0.30 * growthScore + 0.20 * sizeScore + 0.30 * indiaScore + 0.20 * headroomScore;
            score = Math.round(score * 100.0) / 100.0;
            String explanation = String.format(Locale.ROOT,
                    "Germany-reported imports of chapter %s (%s) were USD %s in %d, with demand CAGR %s. India held %s%% share (rank %s), a change of %s pp since %d. Top-3 supplier share was %s%% and HHI %s. Factor percentiles: demand growth %.0f, market size %.0f, India momentum %.0f, competitive headroom %.0f. This is a screening signal, not a profitability forecast.",
                    ch.code, ch.name, m.world == null ? "n/a" : m.world.toPlainString(), m.year, fmtPct(g), fmt(m.indiaShare), m.indiaRank == null ? "n/a" : m.indiaRank,
                    fmt(m.indiaShareChange), ch.byYear.firstKey(), fmt(m.cr3), fmt(m.hhi), growthScore, sizeScore, indiaScore, headroomScore);
            opps.add(new Opp(ch.id, score, AnalyticsMath.signal(score), sizeScore, growthScore, indiaScore, headroomScore, explanation));
        }
        opps.sort(Comparator.comparingDouble(Opp::score).reversed().thenComparingDouble(o -> -latestMetrics.get(o.cid).world.doubleValue()));
        int rank = 1;
        for (Opp o : opps) {
            jdbc.sql("""
                    INSERT INTO intelligence.market_opportunity(run_id, year, commodity_id, rank, opportunity_score, signal, demand_size_score, demand_growth_score, india_momentum_score, headroom_score, explanation)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """).params(runId, latestYear, o.cid, rank++, o.score, o.signal,
                    AnalyticsMath.round(o.size, 2), AnalyticsMath.round(o.growth, 2), AnalyticsMath.round(o.india, 2), AnalyticsMath.round(o.headroom, 2), o.explanation).update();
        }

        // Deterministic risk assessments for the latest year
        for (ChapterAgg ch : chapters.values()) {
            YearMetrics m = latestMetrics.get(ch.id);
            if (m == null) continue;
            addRisk(runId, latestYear, ch.id, "SUPPLIER_CONCENTRATION", AnalyticsMath.concentrationBand(m.hhi), m.hhi,
                    String.format(Locale.ROOT, "HHI %s on a 0-10,000 scale across %d suppliers (%s).", fmt(m.hhi), m.supplierCount, m.completeness));
            String topBand = m.topShare >= 50 ? "HIGH" : m.topShare >= 30 ? "MODERATE" : "LOW";
            addRisk(runId, latestYear, ch.id, "TOP_SUPPLIER_DEPENDENCY", topBand, m.topShare,
                    String.format(Locale.ROOT, "Largest supplier %s accounts for %s%% of Germany-reported imports.", m.topIso == null ? "n/a" : m.topIso, fmt(m.topShare)));
            if (m.yoy != null) addRisk(runId, latestYear, ch.id, "IMPORT_DECLINE", m.yoy <= -10 ? "HIGH" : m.yoy < 0 ? "MODERATE" : "LOW", m.yoy,
                    String.format(Locale.ROOT, "Latest year German import growth was %s%%.", fmt(m.yoy)));
            if (m.volatility != null) addRisk(runId, latestYear, ch.id, "TRADE_VOLATILITY", m.volatility >= 30 ? "HIGH" : m.volatility >= 15 ? "MODERATE" : "LOW", m.volatility,
                    String.format(Locale.ROOT, "Coefficient of variation of annual German import values was %s%%.", fmt(m.volatility)));
            if (m.indiaShareChange <= -1) addRisk(runId, latestYear, ch.id, "INDIA_SHARE_EROSION", m.indiaShareChange <= -2 ? "HIGH" : "MODERATE", m.indiaShareChange,
                    String.format(Locale.ROOT, "India's share of German imports changed by %s percentage points since %d.", fmt(m.indiaShareChange), ch.byYear.firstKey()));
            if (!"COMPLETE".equals(m.completeness)) addRisk(runId, latestYear, ch.id, "DATA_COVERAGE", "HIGH", m.coverage == null ? null : m.coverage * 100,
                    "Partner rows do not reconcile with the reported World total within 5%; HHI/market shares are flagged and excluded from opportunity ranking.");
        }

        String years = chapters.values().stream().flatMap(c -> c.byYear.keySet().stream()).min(Integer::compareTo).map(min ->
                min + "-" + chapters.values().stream().flatMap(c -> c.byYear.keySet().stream()).max(Integer::compareTo).orElse(min)).orElse(null);
        jdbc.sql("UPDATE analytics.computation_run SET status='COMPLETED', completed_at=?, years_covered=?, chapter_count=?, latest_year=? WHERE id=?")
                .params(OffsetDateTime.now(), years, chapters.size(), latestYear == 0 ? null : latestYear, runId).update();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("runId", runId);
        out.put("status", "COMPLETED");
        out.put("methodologyVersion", methodologyVersion);
        out.put("latestYear", latestYear == 0 ? null : latestYear);
        out.put("chapterCount", chapters.size());
        out.put("yearsCovered", years);
        out.put("eligibleChapters", eligible.size());
        out.put("opportunitiesRanked", opps.size());
        out.put("inputBatches", batches);
        return out;
    }

    private interface Extractor { Double get(Long id); }
    private List<Double> pop(List<ChapterAgg> rows, Extractor ex) {
        List<Double> out = new ArrayList<>();
        for (ChapterAgg ch : rows) { Double v = ex.get(ch.id); if (v != null) out.add(v); }
        return out;
    }

    private void addRisk(Long runId, int year, long commodityId, String type, String band, Double value, String desc) {
        jdbc.sql("INSERT INTO intelligence.risk_assessment(run_id, year, commodity_id, risk_type, band, metric_value, description) VALUES (?, ?, ?, ?, ?, ?, ?)")
                .params(runId, year, commodityId, type, band, AnalyticsMath.round(value, 4), desc).update();
    }

    private void insertMarketShares(Long runId, long commodityId, YearMetrics m) {
        int rank = 1;
        for (Map.Entry<String, BigDecimal> e : m.sortedPartners) {
            double share = m.shares.getOrDefault(e.getKey(), 0.0);
            jdbc.sql("""
                    INSERT INTO analytics.market_share(run_id, year, commodity_id, partner_country_id, import_value_usd, share_pct, supplier_rank)
                    VALUES (?, ?, ?, (SELECT id FROM core.country WHERE iso3 = ?), ?, ?, ?)
                    """).params(runId, m.year, commodityId, e.getKey(), e.getValue(), AnalyticsMath.round(share, 6), rank++).update();
        }
    }

    private YearMetrics computeYear(ChapterAgg ch, int year, Map<String, BigDecimal> rawPartners) {
        YearMetrics m = new YearMetrics();
        m.year = year;
        m.partners = new LinkedHashMap<>(rawPartners);
        m.world = rawPartners.get("WLD");
        List<Map.Entry<String, BigDecimal>> ps = new ArrayList<>();
        BigDecimal sum = BigDecimal.ZERO;
        for (Map.Entry<String, BigDecimal> e : rawPartners.entrySet()) {
            if ("WLD".equals(e.getKey())) continue;
            ps.add(e);
            sum = sum.add(e.getValue() == null ? BigDecimal.ZERO : e.getValue());
        }
        ps.sort((a, b) -> b.getValue().compareTo(a.getValue()));
        m.sortedPartners = ps;
        m.partnersSum = sum;
        m.supplierCount = ps.size();
        double denom;
        if (m.world != null && m.world.signum() > 0) {
            m.coverage = sum.doubleValue() / m.world.doubleValue();
            denom = m.world.doubleValue();
            m.completeness = (m.coverage >= 0.95 && m.coverage <= 1.05) ? "COMPLETE" : "LOW_COVERAGE";
        } else {
            m.coverage = null;
            denom = sum.doubleValue();
            m.completeness = "LOW_COVERAGE";
        }
        List<Double> shares = new ArrayList<>();
        int rank = 1;
        for (Map.Entry<String, BigDecimal> e : ps) {
            double share = denom > 0 ? e.getValue().doubleValue() / denom * 100.0 : 0.0;
            m.shares.put(e.getKey(), share);
            shares.add(share);
            if ("IND".equals(e.getKey())) { m.indiaRank = rank; }
            rank++;
        }
        m.hhi = AnalyticsMath.hhi(shares);
        m.cr3 = AnalyticsMath.topNShare(shares, 3);
        if (!ps.isEmpty()) {
            m.topIso = ps.get(0).getKey();
            m.topShare = m.shares.getOrDefault(m.topIso, 0.0);
        } else { m.topShare = 0.0; }
        m.indiaShare = m.shares.getOrDefault("IND", 0.0);
        m.indiaShareChange = 0.0;
        return m;
    }

    private String demandBand(Double cagr) {
        if (cagr == null) return "UNKNOWN";
        if (cagr >= 5) return "GROWING";
        if (cagr <= -5) return "DECLINING";
        return "STABLE";
    }

    private static String fmt(Double v) { return v == null ? "n/a" : String.format(Locale.ROOT, "%.2f", v); }
    private static String fmtPct(Double v) { return v == null ? "n/a" : String.format(Locale.ROOT, "%.2f%%", v); }

    private static class ChapterAgg {
        final long id; final String code; final String name;
        final TreeMap<Integer, Map<String, BigDecimal>> byYear = new TreeMap<>();
        ChapterAgg(long id, String code, String name) { this.id = id; this.code = code; this.name = name; }
    }

    private static class YearMetrics {
        int year;
        Map<String, BigDecimal> partners;
        BigDecimal world;
        BigDecimal partnersSum;
        Double coverage;
        String completeness;
        List<Map.Entry<String, BigDecimal>> sortedPartners;
        int supplierCount;
        Map<String, Double> shares = new LinkedHashMap<>();
        Double hhi;
        Double cr3;
        String topIso;
        double topShare;
        double indiaShare;
        Integer indiaRank;
        double indiaShareChange;
        Double yoy;
        Double volatility;
    }
}

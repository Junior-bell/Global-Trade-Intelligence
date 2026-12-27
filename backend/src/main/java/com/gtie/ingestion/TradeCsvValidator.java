package com.gtie.ingestion;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Predicate;

/** Pure validation + normalization rules for a parsed CSV row. Unit-testable without Spring or a DB. */
public class TradeCsvValidator {
    public record CountryRef(long id, String iso3, boolean world) {}
    public record CommodityRef(long id, String code) {}
    public record ValidRow(long reporterId, long partnerId, boolean partnerWorld, int year, String flow, String hsVersion,
                           long hsCodeId, long commodityId, BigDecimal tradeValue, BigDecimal netWeight, BigDecimal quantity) {}
    public record Issue(String field, String code, String message, String severity) {}
    public record Result(ValidRow row, List<Issue> issues, boolean duplicate) {
        public boolean valid() { return row != null && !duplicate; }
    }

    public Result validate(CsvTradeParser.ParsedRow r, Map<String, CountryRef> countries, Map<String, CommodityRef> commodities,
                           Map<String, Long> hsCodes, String hsVersion, Set<String> seenInBatch, Predicate<ValidRow> existsInCore) {
        List<Issue> issues = new ArrayList<>();
        CountryRef reporter = country(r.reporter(), countries);
        if (reporter == null) issues.add(err("reporter", "UNKNOWN_COUNTRY", "Unknown reporter country: " + r.reporter()));
        else if (reporter.world()) issues.add(err("reporter", "INVALID_REPORTER", "World cannot be a reporter"));
        CountryRef partner = country(r.partner(), countries);
        if (partner == null) issues.add(err("partner", "UNKNOWN_COUNTRY", "Unknown partner country: " + r.partner()));

        Integer year = null;
        try { year = Integer.parseInt(r.year().trim()); } catch (Exception ignored) {}
        if (year == null || year < 2021 || year > 2025) { year = null; issues.add(err("year", "INVALID_YEAR", "Year must be an integer between 2021 and 2025")); }

        String flow = normalizeFlow(r.flow());
        if (flow == null) issues.add(err("flow", "INVALID_FLOW", "Flow must be IMPORT/EXPORT (or X/M in Comtrade files)"));

        String hs = normalizeHs(r.hsCode());
        CommodityRef commodity = hs == null ? null : commodities.get(hs);
        Long hsCodeId = hs == null ? null : hsCodes.get(hsVersion + "|" + hs);
        if (hs == null) issues.add(err("hs_code", "INVALID_HS_CODE", "HS chapter must be a 1-2 digit chapter code"));
        else if (commodity == null || hsCodeId == null) issues.add(err("hs_code", "UNKNOWN_HS_CODE", "Chapter " + hs + " is not one of the 20 selected GTIE v0.1 chapters"));

        BigDecimal value = decimal(r.tradeValue(), "trade_value_usd", true, issues);
        BigDecimal netWeight = decimal(r.netWeight(), "net_weight", false, issues);
        BigDecimal quantity = decimal(r.quantity(), "quantity", false, issues);

        if (!issues.isEmpty()) return new Result(null, issues, false);

        String naturalKey = reporter.id() + "|" + partner.id() + "|" + year + "|" + flow + "|" + hsVersion + "|" + commodity.code();
        if (!seenInBatch.add(naturalKey)) {
            return new Result(null, List.of(new Issue("record", "DUPLICATE_RECORD", "Duplicate natural key in this file", "WARNING")), true);
        }
        ValidRow row = new ValidRow(reporter.id(), partner.id(), partner.world(), year, flow, hsVersion, hsCodeId, commodity.id(), value, netWeight, quantity);
        if (existsInCore.test(row)) {
            return new Result(null, List.of(new Issue("record", "DUPLICATE_EXISTING", "An active record with this natural key already exists in core", "WARNING")), true);
        }
        return new Result(row, List.of(), false);
    }

    public static String countryKey(String raw) {
        return raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
    }

    private CountryRef country(String raw, Map<String, CountryRef> countries) {
        if (raw == null || raw.isBlank()) return null;
        CountryRef c = countries.get(countryKey(raw));
        if (c == null) c = countries.get("NAME:" + raw.trim().toLowerCase(Locale.ROOT));
        return c;
    }

    public static String normalizeFlow(String raw) {
        if (raw == null) return null;
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "X", "EXPORT", "EXPORTS" -> "EXPORT";
            case "M", "IMPORT", "IMPORTS" -> "IMPORT";
            default -> null;
        };
    }

    public static String normalizeHs(String raw) {
        if (raw == null) return null;
        String s = raw.trim().replace("\"", "").replace("'", "");
        if (!s.matches("\\d{1,2}")) return null;
        return s.length() == 1 ? "0" + s : s;
    }

    private BigDecimal decimal(String raw, String field, boolean required, List<Issue> issues) {
        if (raw == null || raw.isBlank()) {
            if (required) issues.add(err(field, "REQUIRED", field + " is required"));
            return null;
        }
        try {
            BigDecimal v = new BigDecimal(raw.trim().replace(",", ""));
            if (v.signum() < 0) { issues.add(err(field, "NEGATIVE_VALUE", field + " must not be negative")); return null; }
            return v;
        } catch (NumberFormatException e) {
            issues.add(err(field, "INVALID_NUMBER", field + " is not a valid number: " + raw));
            return null;
        }
    }

    private Issue err(String field, String code, String message) { return new Issue(field, code, message, "ERROR"); }
}

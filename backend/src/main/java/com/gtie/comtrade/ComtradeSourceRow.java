package com.gtie.comtrade;

import java.math.BigDecimal;
import java.util.Map;

/**
 * One official UN Comtrade preview observation, preserving every source field.
 *
 * <p>Codes are stored as strings so leading zeroes are never lost. Decimal
 * measures are {@link BigDecimal} values parsed directly from the source JSON
 * text, never doubles. The original JSON object for this observation is kept
 * verbatim in {@link #rawJson()} for auditability.
 *
 * <p>This is a source-row carrier only. It does not decide whether a row is
 * eligible for GTIE's analytical dataset, is an aggregate or a leaf, or is
 * required for a particular report.
 */
public record ComtradeSourceRow(
        String typeCode,
        String freqCode,
        Long refPeriodId,
        Integer refYear,
        Integer refMonth,
        String period,
        String reporterCode,
        String reporterISO,
        String reporterDesc,
        String flowCode,
        String flowDesc,
        String partnerCode,
        String partnerISO,
        String partnerDesc,
        String partner2Code,
        String partner2ISO,
        String partner2Desc,
        String classificationCode,
        String classificationSearchCode,
        Boolean isOriginalClassification,
        String cmdCode,
        String cmdDesc,
        Integer aggrLevel,
        Boolean isLeaf,
        String customsCode,
        String customsDesc,
        String mosCode,
        String motCode,
        String motDesc,
        String qtyUnitCode,
        String qtyUnitAbbr,
        BigDecimal qty,
        Boolean isQtyEstimated,
        String altQtyUnitCode,
        String altQtyUnitAbbr,
        BigDecimal altQty,
        Boolean isAltQtyEstimated,
        BigDecimal netWgt,
        Boolean isNetWgtEstimated,
        BigDecimal grossWgt,
        Boolean isGrossWgtEstimated,
        BigDecimal cifvalue,
        BigDecimal fobvalue,
        BigDecimal primaryValue,
        Integer legacyEstimationFlag,
        Boolean isReported,
        Boolean isAggregate,
        String rawJson
) {
    public ComtradeSourceRow {
        if (rawJson == null || rawJson.isBlank()) {
            throw new IllegalArgumentException("rawJson is required");
        }
    }

    static ComtradeSourceRow fromValues(Map<String, Object> values, String rawJson) {
        return new ComtradeSourceRow(
                str(values, "typeCode"),
                str(values, "freqCode"),
                lng(values, "refPeriodId"),
                integer(values, "refYear"),
                integer(values, "refMonth"),
                str(values, "period"),
                str(values, "reporterCode"),
                str(values, "reporterISO"),
                str(values, "reporterDesc"),
                str(values, "flowCode"),
                str(values, "flowDesc"),
                str(values, "partnerCode"),
                str(values, "partnerISO"),
                str(values, "partnerDesc"),
                str(values, "partner2Code"),
                str(values, "partner2ISO"),
                str(values, "partner2Desc"),
                str(values, "classificationCode"),
                str(values, "classificationSearchCode"),
                bool(values, "isOriginalClassification"),
                str(values, "cmdCode"),
                str(values, "cmdDesc"),
                integer(values, "aggrLevel"),
                bool(values, "isLeaf"),
                str(values, "customsCode"),
                str(values, "customsDesc"),
                str(values, "mosCode"),
                str(values, "motCode"),
                str(values, "motDesc"),
                str(values, "qtyUnitCode"),
                str(values, "qtyUnitAbbr"),
                decimal(values, "qty"),
                bool(values, "isQtyEstimated"),
                str(values, "altQtyUnitCode"),
                str(values, "altQtyUnitAbbr"),
                decimal(values, "altQty"),
                bool(values, "isAltQtyEstimated"),
                decimal(values, "netWgt"),
                bool(values, "isNetWgtEstimated"),
                decimal(values, "grossWgt"),
                bool(values, "isGrossWgtEstimated"),
                decimal(values, "cifvalue"),
                decimal(values, "fobvalue"),
                decimal(values, "primaryValue"),
                integer(values, "legacyEstimationFlag"),
                bool(values, "isReported"),
                bool(values, "isAggregate"),
                rawJson);
    }

    private static String str(Map<String, Object> values, String field) {
        return (String) values.get(field);
    }

    private static Integer integer(Map<String, Object> values, String field) {
        return (Integer) values.get(field);
    }

    private static Long lng(Map<String, Object> values, String field) {
        return (Long) values.get(field);
    }

    private static Boolean bool(Map<String, Object> values, String field) {
        return (Boolean) values.get(field);
    }

    private static BigDecimal decimal(Map<String, Object> values, String field) {
        return (BigDecimal) values.get(field);
    }
}

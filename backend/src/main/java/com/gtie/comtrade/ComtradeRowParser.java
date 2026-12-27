package com.gtie.comtrade;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Structural parser for one Comtrade preview data object.
 *
 * <p>This class validates JSON shape and primitive types only. It does not
 * filter rows, interpret aggregate/leaf flags, or decide analytical
 * eligibility; those are business-validation concerns outside this adapter.
 */
final class ComtradeRowParser {
    /**
     * Complete official preview row schema. Every field must be present as an
     * explicit key: a missing key is a structural error, while an explicit JSON
     * null is retained for the nullable fields.
     */
    private static final List<String> ROW_FIELDS = List.of(
            "typeCode", "freqCode", "refPeriodId", "refYear", "refMonth", "period",
            "reporterCode", "reporterISO", "reporterDesc", "flowCode", "flowDesc",
            "partnerCode", "partnerISO", "partnerDesc", "partner2Code", "partner2ISO", "partner2Desc",
            "classificationCode", "classificationSearchCode", "isOriginalClassification",
            "cmdCode", "cmdDesc", "aggrLevel", "isLeaf", "customsCode", "customsDesc",
            "mosCode", "motCode", "motDesc", "qtyUnitCode", "qtyUnitAbbr",
            "qty", "isQtyEstimated", "altQtyUnitCode", "altQtyUnitAbbr", "altQty", "isAltQtyEstimated",
            "netWgt", "isNetWgtEstimated", "grossWgt", "isGrossWgtEstimated",
            "cifvalue", "fobvalue", "primaryValue", "legacyEstimationFlag", "isReported", "isAggregate");
    private static final Set<String> ROW_FIELD_SET = Set.copyOf(ROW_FIELDS);

    private ComtradeRowParser() {
    }

    static ComtradeSourceRow parseRow(JsonParser parser, String sourceText, int index) throws IOException {
        String rowPath = "data[" + index + "]";
        long start = parser.currentTokenLocation().getCharOffset();
        Map<String, Object> values = new LinkedHashMap<>();
        Set<String> seen = new HashSet<>();

        while (true) {
            JsonToken token = parser.nextToken();
            if (token == JsonToken.END_OBJECT) {
                break;
            }
            if (token == null) {
                throw invalid(rowPath, "unexpected end of JSON object");
            }
            if (token != JsonToken.FIELD_NAME) {
                throw invalid(rowPath, "expected a field name");
            }
            String field = parser.currentName();
            if (!ROW_FIELD_SET.contains(field)) {
                throw invalid(rowPath, "unknown field '" + field + "'");
            }
            String fieldPath = rowPath + "." + field;
            if (!seen.add(field)) {
                throw invalid(fieldPath, "duplicate field");
            }
            JsonToken valueToken = parser.nextToken();
            if (valueToken == null) {
                throw invalid(fieldPath, "missing value");
            }
            values.put(field, parseValue(parser, valueToken, fieldPath, field));
        }

        long end = parser.currentLocation().getCharOffset();
        if (start < 0 || end < start || end > sourceText.length()) {
            throw new IllegalStateException("Unable to locate source JSON for " + rowPath);
        }
        List<String> missing = new ArrayList<>();
        for (String field : ROW_FIELDS) {
            if (!seen.contains(field)) {
                missing.add(field);
            }
        }
        if (!missing.isEmpty()) {
            throw invalid(rowPath, "missing required field(s): " + String.join(", ", missing));
        }
        return ComtradeSourceRow.fromValues(values, sourceText.substring((int) start, (int) end));
    }

    private static Object parseValue(JsonParser parser, JsonToken token, String path, String field)
            throws IOException {
        return switch (field) {
            case "typeCode", "freqCode", "period", "flowCode",
                 "classificationCode", "classificationSearchCode", "cmdCode",
                 "customsCode", "mosCode" -> requiredText(parser, token, path);

            // Numeric-origin codes accept JSON integers or quoted codes; strings are
            // kept verbatim so leading zeroes survive.
            case "reporterCode", "partnerCode", "partner2Code", "motCode",
                 "qtyUnitCode", "altQtyUnitCode" -> requiredCode(parser, token, path);

            case "reporterISO", "reporterDesc", "flowDesc", "partnerISO", "partnerDesc",
                 "partner2ISO", "partner2Desc", "cmdDesc", "customsDesc", "motDesc",
                 "qtyUnitAbbr", "altQtyUnitAbbr" -> nullableString(parser, token, path);

            case "refPeriodId" -> requiredLong(parser, token, path);
            case "refYear", "refMonth", "legacyEstimationFlag" -> requiredInt(parser, token, path);
            case "aggrLevel" -> nullableInt(parser, token, path);

            case "isOriginalClassification", "isQtyEstimated", "isAltQtyEstimated",
                 "isNetWgtEstimated", "isGrossWgtEstimated", "isReported", "isAggregate" ->
                    requiredBoolean(parser, token, path);
            case "isLeaf" -> nullableBoolean(parser, token, path);

            case "qty", "altQty", "netWgt", "grossWgt",
                 "cifvalue", "fobvalue", "primaryValue" -> nullableDecimal(parser, token, path);

            default -> throw invalid(path, "unsupported source field");
        };
    }

    private static String requiredText(JsonParser parser, JsonToken token, String path) throws IOException {
        if (token == JsonToken.VALUE_NULL) {
            throw invalid(path, "null is not allowed; expected string");
        }
        if (token != JsonToken.VALUE_STRING) {
            throw invalid(path, "expected string, found " + describe(token));
        }
        String value = parser.getText();
        if (value.isBlank()) {
            throw invalid(path, "must not be blank");
        }
        return value;
    }

    private static String requiredCode(JsonParser parser, JsonToken token, String path) throws IOException {
        if (token == JsonToken.VALUE_NULL) {
            throw invalid(path, "null is not allowed; expected integer or string code");
        }
        if (token == JsonToken.VALUE_STRING) {
            String value = parser.getText();
            if (value.isBlank()) {
                throw invalid(path, "code string must not be blank");
            }
            return value;
        }
        if (token == JsonToken.VALUE_NUMBER_INT) {
            return parser.getBigIntegerValue().toString();
        }
        throw invalid(path, "expected integer or string code, found " + describe(token));
    }

    private static String nullableString(JsonParser parser, JsonToken token, String path) throws IOException {
        if (token == JsonToken.VALUE_NULL) {
            return null;
        }
        if (token == JsonToken.VALUE_STRING) {
            return parser.getText();
        }
        throw invalid(path, "expected string or null, found " + describe(token));
    }

    private static long requiredLong(JsonParser parser, JsonToken token, String path) throws IOException {
        if (token == JsonToken.VALUE_NULL) {
            throw invalid(path, "null is not allowed; expected integer");
        }
        if (token != JsonToken.VALUE_NUMBER_INT) {
            throw invalid(path, "expected integer, found " + describe(token));
        }
        BigInteger value = parser.getBigIntegerValue();
        if (value.compareTo(BigInteger.valueOf(Long.MIN_VALUE)) < 0
                || value.compareTo(BigInteger.valueOf(Long.MAX_VALUE)) > 0) {
            throw invalid(path, "integer is outside the supported 64-bit range");
        }
        return value.longValue();
    }

    private static int requiredInt(JsonParser parser, JsonToken token, String path) throws IOException {
        if (token == JsonToken.VALUE_NULL) {
            throw invalid(path, "null is not allowed; expected integer");
        }
        if (token != JsonToken.VALUE_NUMBER_INT) {
            throw invalid(path, "expected integer, found " + describe(token));
        }
        BigInteger value = parser.getBigIntegerValue();
        if (value.compareTo(BigInteger.valueOf(Integer.MIN_VALUE)) < 0
                || value.compareTo(BigInteger.valueOf(Integer.MAX_VALUE)) > 0) {
            throw invalid(path, "integer is outside the supported 32-bit range");
        }
        return value.intValue();
    }

    private static Integer nullableInt(JsonParser parser, JsonToken token, String path) throws IOException {
        if (token == JsonToken.VALUE_NULL) {
            return null;
        }
        return requiredInt(parser, token, path);
    }

    private static boolean requiredBoolean(JsonParser parser, JsonToken token, String path) throws IOException {
        if (token == JsonToken.VALUE_NULL) {
            throw invalid(path, "null is not allowed; expected boolean");
        }
        if (token != JsonToken.VALUE_TRUE && token != JsonToken.VALUE_FALSE) {
            throw invalid(path, "expected boolean, found " + describe(token));
        }
        return parser.getBooleanValue();
    }

    private static Boolean nullableBoolean(JsonParser parser, JsonToken token, String path) throws IOException {
        if (token == JsonToken.VALUE_NULL) {
            return null;
        }
        return requiredBoolean(parser, token, path);
    }

    private static BigDecimal nullableDecimal(JsonParser parser, JsonToken token, String path) throws IOException {
        if (token == JsonToken.VALUE_NULL) {
            return null;
        }
        if (token != JsonToken.VALUE_NUMBER_INT && token != JsonToken.VALUE_NUMBER_FLOAT) {
            throw invalid(path, "expected decimal number or null, found " + describe(token));
        }
        return parser.getDecimalValue();
    }

    private static String describe(JsonToken token) {
        if (token == null) {
            return "end of input";
        }
        return switch (token) {
            case VALUE_NULL -> "null";
            case VALUE_STRING -> "string";
            case VALUE_NUMBER_INT -> "integer";
            case VALUE_NUMBER_FLOAT -> "decimal";
            case VALUE_TRUE, VALUE_FALSE -> "boolean";
            case START_OBJECT -> "object";
            case START_ARRAY -> "array";
            default -> token.name().toLowerCase();
        };
    }

    private static IllegalArgumentException invalid(String path, String message) {
        return new IllegalArgumentException("Invalid Comtrade JSON at " + path + ": " + message);
    }
}

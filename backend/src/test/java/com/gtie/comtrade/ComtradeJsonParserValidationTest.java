package com.gtie.comtrade;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ComtradeJsonParserValidationTest {
    private final ComtradeJsonParser parser = new ComtradeJsonParser();

    @Test
    void distinguishesMissingKeysFromExplicitNullValues() {
        Row withExplicitNulls = new Row()
                .with("reporterDesc", "null")
                .with("cifvalue", "null")
                .with("netWgt", "null")
                .with("fobvalue", "null")
                .with("primaryValue", "null")
                .with("aggrLevel", "null")
                .with("isLeaf", "null")
                .with("qty", "null");
        ComtradeSourceRow parsed = parse(response(withExplicitNulls)).data().get(0);

        assertEquals(null, parsed.reporterDesc());
        assertEquals(null, parsed.cifvalue());
        assertEquals(null, parsed.netWgt());
        assertEquals(null, parsed.fobvalue());
        assertEquals(null, parsed.primaryValue());
        assertEquals(null, parsed.aggrLevel());
        assertEquals(null, parsed.isLeaf());
        assertEquals(null, parsed.qty());
        assertEquals(withExplicitNulls.json(), parsed.rawJson());
        assertTrue(parsed.rawJson().contains("\"netWgt\":null"));

        Row missingNullable = new Row().without("cifvalue");
        IllegalArgumentException missing = assertThrows(IllegalArgumentException.class,
                () -> parse(response(missingNullable)));
        assertTrue(missing.getMessage().contains("data[0]"), missing.getMessage());
        assertTrue(missing.getMessage().contains("missing required field(s)"), missing.getMessage());
        assertTrue(missing.getMessage().contains("cifvalue"), missing.getMessage());

        Row missingSeveral = new Row().without("partner2Code").without("netWgt").without("isAggregate");
        IllegalArgumentException missingMultiple = assertThrows(IllegalArgumentException.class,
                () -> parse(response(missingSeveral)));
        assertTrue(missingMultiple.getMessage().contains("partner2Code"), missingMultiple.getMessage());
        assertTrue(missingMultiple.getMessage().contains("netWgt"), missingMultiple.getMessage());
        assertTrue(missingMultiple.getMessage().contains("isAggregate"), missingMultiple.getMessage());

        assertRowError(new Row().without("cmdCode"), "data[0]", "missing required field(s)", "cmdCode");
    }

    @Test
    void rejectsNullOnlyWhereFieldIsNotStructurallyNullable() {
        assertRowError(new Row().with("cmdCode", "null"),
                "data[0].cmdCode", "null is not allowed; expected string");
        assertRowError(new Row().with("reporterCode", "null"),
                "data[0].reporterCode", "null is not allowed; expected integer or string code");
        assertRowError(new Row().with("refYear", "null"),
                "data[0].refYear", "null is not allowed; expected integer");
        assertRowError(new Row().with("isAggregate", "null"),
                "data[0].isAggregate", "null is not allowed; expected boolean");
        assertRowError(new Row().with("qtyUnitCode", "null"),
                "data[0].qtyUnitCode", "null is not allowed; expected integer or string code");
    }

    @Test
    void rejectsUnknownAndDuplicateFieldsInsteadOfSilentlyDroppingThem() {
        assertRowError(new Row().with("unexpectedSourceField", "123"),
                "data[0]", "unknown field 'unexpectedSourceField'");

        Row duplicateRow = new Row();
        String duplicateJson = "{\"elapsedTime\":\"0.01 secs\",\"count\":1,\"data\":["
                + duplicateRow.jsonWithDuplicate("cmdCode", "\"03\"") + "],\"error\":\"\"}";
        IllegalArgumentException duplicate = assertThrows(IllegalArgumentException.class,
                () -> parse(duplicateJson));
        assertTrue(duplicate.getMessage().contains("data[0]"), duplicate.getMessage());
        assertTrue(duplicate.getMessage().toLowerCase().contains("duplicate field"), duplicate.getMessage());
        assertTrue(duplicate.getMessage().contains("cmdCode"), duplicate.getMessage());

        String valid = response(new Row());
        String duplicateRoot = valid.replaceFirst("\\{\"elapsedTime\":\"0.01 secs\"",
                "{\"elapsedTime\":\"0.01 secs\",\"elapsedTime\":\"again\"");
        IllegalArgumentException rootDuplicate = assertThrows(IllegalArgumentException.class,
                () -> parse(duplicateRoot));
        assertTrue(rootDuplicate.getMessage().toLowerCase().contains("duplicate field"), rootDuplicate.getMessage());
        assertTrue(rootDuplicate.getMessage().contains("elapsedTime"), rootDuplicate.getMessage());
    }

    @Test
    void preservesLeadingZeroesQuotedCodesAndNonDefaultDimensions() {
        Row row = new Row()
                .with("reporterCode", "\"0699\"")
                .with("partnerCode", "\"0276\"")
                .with("partner2Code", "\"00\"")
                .with("motCode", "\"03100\"")
                .with("qtyUnitCode", "\"08\"")
                .with("altQtyUnitCode", "\"04\"")
                .with("cmdCode", "\"030111\"")
                .with("customsCode", "\"C01\"")
                .with("mosCode", "\"Mode 1\"");

        ComtradeSourceRow parsed = parse(response(row)).data().get(0);

        assertEquals("0699", parsed.reporterCode());
        assertEquals("0276", parsed.partnerCode());
        assertEquals("00", parsed.partner2Code());
        assertEquals("03100", parsed.motCode());
        assertEquals("08", parsed.qtyUnitCode());
        assertEquals("04", parsed.altQtyUnitCode());
        assertEquals("030111", parsed.cmdCode());
        assertEquals("C01", parsed.customsCode());
        assertEquals("Mode 1", parsed.mosCode());
        assertEquals(row.json(), parsed.rawJson());

        ComtradeSourceRow numericCodes = parse(response(new Row())).data().get(0);
        assertEquals("699", numericCodes.reporterCode());
        assertEquals("276", numericCodes.partnerCode());
        assertEquals("0", numericCodes.partner2Code());
        assertEquals("0", numericCodes.motCode());
        assertEquals("8", numericCodes.qtyUnitCode());
        assertEquals("C00", numericCodes.customsCode());
        assertEquals("0", numericCodes.mosCode());
    }

    @Test
    void preservesDecimalPrecisionScaleAndExponentLexemesWithoutFloatingPoint() {
        Row row = new Row()
                .with("primaryValue", "12345678901234567890.123456789012345678901234567890")
                .with("fobvalue", "0.10")
                .with("cifvalue", "1e3")
                .with("qty", "1.2300")
                .with("altQty", "2.500")
                .with("netWgt", "0.000000000000000000000001")
                .with("grossWgt", "null");

        ComtradeSourceRow parsed = parse(response(row)).data().get(0);

        assertEquals(new BigDecimal("12345678901234567890.123456789012345678901234567890"),
                parsed.primaryValue());
        assertEquals("12345678901234567890123456789012345678901234567890",
                parsed.primaryValue().unscaledValue().toString());
        assertEquals(30, parsed.primaryValue().scale());
        assertEquals(new BigDecimal("0.10"), parsed.fobvalue());
        assertEquals("0.10", parsed.fobvalue().toString());
        assertEquals(new BigDecimal("1e3"), parsed.cifvalue());
        assertEquals(new BigDecimal("1.2300"), parsed.qty());
        assertEquals("1.2300", parsed.qty().toString());
        assertEquals(new BigDecimal("2.500"), parsed.altQty());
        assertEquals(new BigDecimal("0.000000000000000000000001"), parsed.netWgt());
        assertEquals("0.000000000000000000000001", parsed.netWgt().toPlainString());

        assertEquals(row.json(), parsed.rawJson());
        assertTrue(parsed.rawJson().contains("\"primaryValue\":12345678901234567890.123456789012345678901234567890"));
        assertTrue(parsed.rawJson().contains("\"cifvalue\":1e3"));
        assertTrue(parsed.rawJson().contains("\"qty\":1.2300"));
    }

    @Test
    void preservesRawUnicodeEscapesWhileDecodingFieldText() {
        String rawDescription = "\"Inde " + (char) 92 + "u2013 caf" + (char) 233 + "\"";
        Row row = new Row().with("reporterDesc", rawDescription);

        ComtradeSourceRow parsed = parse(response(row)).data().get(0);

        assertEquals("Inde \u2013 caf\u00e9", parsed.reporterDesc());
        assertEquals(row.json(), parsed.rawJson());
        assertTrue(parsed.rawJson().contains((char) 92 + "u2013"));
    }

    @Test
    void rejectsWrongFieldTypesBlankTextAndOutOfRangeIntegersWithFieldPaths() {
        assertRowError(new Row().with("cmdCode", "854430"),
                "data[0].cmdCode", "expected string, found integer");
        assertRowError(new Row().with("cmdCode", "\"   \""),
                "data[0].cmdCode", "must not be blank");
        assertRowError(new Row().with("reporterCode", "699.0"),
                "data[0].reporterCode", "expected integer or string code, found decimal");
        assertRowError(new Row().with("reporterCode", "\"   \""),
                "data[0].reporterCode", "code string must not be blank");
        assertRowError(new Row().with("qtyUnitCode", "true"),
                "data[0].qtyUnitCode", "expected integer or string code, found boolean");
        assertRowError(new Row().with("primaryValue", "\"123.45\""),
                "data[0].primaryValue", "expected decimal number or null, found string");
        assertRowError(new Row().with("qty", "true"),
                "data[0].qty", "expected decimal number or null, found boolean");
        assertRowError(new Row().with("fobvalue", "{\"value\":1}"),
                "data[0].fobvalue", "expected decimal number or null, found object");
        assertRowError(new Row().with("refYear", "2022.0"),
                "data[0].refYear", "expected integer, found decimal");
        assertRowError(new Row().with("refPeriodId", "\"20220101\""),
                "data[0].refPeriodId", "expected integer, found string");
        assertRowError(new Row().with("aggrLevel", "\"2\""),
                "data[0].aggrLevel", "expected integer, found string");
        assertRowError(new Row().with("isAggregate", "\"true\""),
                "data[0].isAggregate", "expected boolean, found string");
        assertRowError(new Row().with("isLeaf", "1"),
                "data[0].isLeaf", "expected boolean, found integer");
        assertRowError(new Row().with("reporterDesc", "123"),
                "data[0].reporterDesc", "expected string or null, found integer");
        assertRowError(new Row().with("refYear", "2147483648"),
                "data[0].refYear", "outside the supported 32-bit range");
        assertRowError(new Row().with("refPeriodId", "9223372036854775808"),
                "data[0].refPeriodId", "outside the supported 64-bit range");
    }

    @Test
    void reportsTheOffendingRowIndex() {
        Row good = new Row();
        Row bad = new Row().with("refMonth", "1.5");
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> parse(response(good, bad)));
        assertTrue(error.getMessage().contains("data[1].refMonth"), error.getMessage());
        assertTrue(error.getMessage().contains("expected integer, found decimal"), error.getMessage());
    }

    @Test
    void rejectsMalformedEnvelopesCountMismatchTrailingContentAndInvalidUtf8() {
        ComtradePreviewResponse empty = parse(response());
        assertEquals(0, empty.count());
        assertEquals(0, empty.data().size());
        assertEquals("", empty.error());

        String rowJson = new Row().json();
        IllegalArgumentException mismatch = assertThrows(IllegalArgumentException.class,
                () -> parse(responseWithCount(2, rowJson)));
        assertTrue(mismatch.getMessage().contains("root.count"), mismatch.getMessage());
        assertTrue(mismatch.getMessage().contains("does not match data length 1"), mismatch.getMessage());

        IllegalArgumentException negative = assertThrows(IllegalArgumentException.class,
                () -> parse(responseWithCount(-1, rowJson)));
        assertTrue(negative.getMessage().contains("root.count"), negative.getMessage());
        assertTrue(negative.getMessage().contains("non-negative"), negative.getMessage());

        IllegalArgumentException decimalCount = assertThrows(IllegalArgumentException.class,
                () -> parse("{\"elapsedTime\":\"x\",\"count\":1.0,\"data\":[],\"error\":\"\"}"));
        assertTrue(decimalCount.getMessage().contains("root.count"), decimalCount.getMessage());
        assertTrue(decimalCount.getMessage().contains("expected non-negative integer, found decimal"),
                decimalCount.getMessage());

        IllegalArgumentException missingData = assertThrows(IllegalArgumentException.class,
                () -> parse("{\"elapsedTime\":\"x\",\"count\":0,\"error\":\"\"}"));
        assertTrue(missingData.getMessage().contains("missing required field(s)"), missingData.getMessage());
        assertTrue(missingData.getMessage().contains("data"), missingData.getMessage());

        IllegalArgumentException missingError = assertThrows(IllegalArgumentException.class,
                () -> parse("{\"elapsedTime\":\"x\",\"count\":0,\"data\":[]}"));
        assertTrue(missingError.getMessage().contains("missing required field(s)"), missingError.getMessage());
        assertTrue(missingError.getMessage().contains("error"), missingError.getMessage());

        IllegalArgumentException dataObject = assertThrows(IllegalArgumentException.class,
                () -> parse("{\"elapsedTime\":\"x\",\"count\":0,\"data\":{},\"error\":\"\"}"));
        assertTrue(dataObject.getMessage().contains("root.data"), dataObject.getMessage());
        assertTrue(dataObject.getMessage().contains("expected array, found object"), dataObject.getMessage());

        IllegalArgumentException rowScalar = assertThrows(IllegalArgumentException.class,
                () -> parse("{\"elapsedTime\":\"x\",\"count\":1,\"data\":[1],\"error\":\"\"}"));
        assertTrue(rowScalar.getMessage().contains("data[0]"), rowScalar.getMessage());
        assertTrue(rowScalar.getMessage().contains("expected JSON object, found integer"), rowScalar.getMessage());

        IllegalArgumentException rowNull = assertThrows(IllegalArgumentException.class,
                () -> parse("{\"elapsedTime\":\"x\",\"count\":1,\"data\":[null],\"error\":\"\"}"));
        assertTrue(rowNull.getMessage().contains("data[0]"), rowNull.getMessage());
        assertTrue(rowNull.getMessage().contains("expected JSON object, found null"), rowNull.getMessage());

        IllegalArgumentException rootArray = assertThrows(IllegalArgumentException.class, () -> parse("[]"));
        assertTrue(rootArray.getMessage().contains("root"), rootArray.getMessage());
        assertTrue(rootArray.getMessage().contains("expected JSON object, found array"), rootArray.getMessage());

        IllegalArgumentException emptyInput = assertThrows(IllegalArgumentException.class, () -> parse(""));
        assertTrue(emptyInput.getMessage().contains("expected JSON object, found end of input"),
                emptyInput.getMessage());

        IllegalArgumentException nullInput = assertThrows(IllegalArgumentException.class, () -> parser.parse(null));
        assertEquals("Comtrade JSON is required", nullInput.getMessage());

        IllegalArgumentException malformed = assertThrows(IllegalArgumentException.class, () -> parse("{"));
        assertTrue(malformed.getMessage().contains("Invalid Comtrade JSON"), malformed.getMessage());

        IllegalArgumentException trailing = assertThrows(IllegalArgumentException.class,
                () -> parse(response(new Row()) + " {}"));
        assertTrue(trailing.getMessage().contains("trailing"), trailing.getMessage());

        IllegalArgumentException extraRoot = assertThrows(IllegalArgumentException.class,
                () -> parse(response(new Row()).replaceFirst("\\{\"elapsedTime\"",
                        "{\"extra\":1,\"elapsedTime\"")));
        assertTrue(extraRoot.getMessage().contains("root"), extraRoot.getMessage());
        assertTrue(extraRoot.getMessage().contains("unknown field 'extra'"), extraRoot.getMessage());

        IllegalArgumentException unexpectedDetails = assertThrows(IllegalArgumentException.class,
                () -> parse(response(new Row()).replaceFirst("\\{\"elapsedTime\"",
                        "{\"details\":null,\"elapsedTime\"")));
        assertTrue(unexpectedDetails.getMessage().contains("details"), unexpectedDetails.getMessage());

        IllegalArgumentException errorResponse = assertThrows(IllegalArgumentException.class,
                () -> parse("{\"error\":\"rate limit\",\"details\":null}"));
        assertEquals("Comtrade error response: rate limit", errorResponse.getMessage());

        byte[] invalidUtf8 = {'{', (byte) 0xC3, 0x28, '}'};
        IllegalArgumentException badUtf8 = assertThrows(IllegalArgumentException.class,
                () -> parser.parse(invalidUtf8));
        assertTrue(badUtf8.getMessage().contains("Invalid UTF-8"), badUtf8.getMessage());
    }

    private ComtradePreviewResponse parse(String json) {
        return parser.parse(json.getBytes(StandardCharsets.UTF_8));
    }

    private void assertRowError(Row row, String pathFragment, String... messageFragments) {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> parse(response(row)));
        assertTrue(error.getMessage().contains(pathFragment),
                () -> "Expected path '" + pathFragment + "' in: " + error.getMessage());
        for (String fragment : messageFragments) {
            assertTrue(error.getMessage().contains(fragment),
                    () -> "Expected '" + fragment + "' in: " + error.getMessage());
        }
    }

    private static String response(Row... rows) {
        String data = Arrays.stream(rows).map(Row::json).collect(Collectors.joining(","));
        return "{\"elapsedTime\":\"0.01 secs\",\"count\":" + rows.length
                + ",\"data\":[" + data + "],\"error\":\"\"}";
    }

    private static String responseWithCount(int count, String dataElements) {
        return "{\"elapsedTime\":\"0.01 secs\",\"count\":" + count
                + ",\"data\":[" + dataElements + "],\"error\":\"\"}";
    }

    private static final class Row {
        private final Map<String, String> fields = defaultFields();

        Row with(String field, String rawJsonValue) {
            fields.put(field, rawJsonValue);
            return this;
        }

        Row without(String field) {
            fields.remove(field);
            return this;
        }

        String json() {
            return fields.entrySet().stream()
                    .map(entry -> "\"" + entry.getKey() + "\":" + entry.getValue())
                    .collect(Collectors.joining(",", "{", "}"));
        }

        String jsonWithDuplicate(String field, String rawJsonValue) {
            String base = json();
            return base.substring(0, base.length() - 1) + ",\"" + field + "\":" + rawJsonValue + "}";
        }

        private static Map<String, String> defaultFields() {
            Map<String, String> fields = new LinkedHashMap<>();
            fields.put("typeCode", "\"C\"");
            fields.put("freqCode", "\"A\"");
            fields.put("refPeriodId", "20220101");
            fields.put("refYear", "2022");
            fields.put("refMonth", "52");
            fields.put("period", "\"2022\"");
            fields.put("reporterCode", "699");
            fields.put("reporterISO", "null");
            fields.put("reporterDesc", "null");
            fields.put("flowCode", "\"X\"");
            fields.put("flowDesc", "null");
            fields.put("partnerCode", "276");
            fields.put("partnerISO", "null");
            fields.put("partnerDesc", "null");
            fields.put("partner2Code", "0");
            fields.put("partner2ISO", "null");
            fields.put("partner2Desc", "null");
            fields.put("classificationCode", "\"H6\"");
            fields.put("classificationSearchCode", "\"HS\"");
            fields.put("isOriginalClassification", "true");
            fields.put("cmdCode", "\"030111\"");
            fields.put("cmdDesc", "null");
            fields.put("aggrLevel", "null");
            fields.put("isLeaf", "null");
            fields.put("customsCode", "\"C00\"");
            fields.put("customsDesc", "null");
            fields.put("mosCode", "\"0\"");
            fields.put("motCode", "0");
            fields.put("motDesc", "null");
            fields.put("qtyUnitCode", "8");
            fields.put("qtyUnitAbbr", "null");
            fields.put("qty", "12.500");
            fields.put("isQtyEstimated", "false");
            fields.put("altQtyUnitCode", "8");
            fields.put("altQtyUnitAbbr", "null");
            fields.put("altQty", "12.500");
            fields.put("isAltQtyEstimated", "false");
            fields.put("netWgt", "10.25");
            fields.put("isNetWgtEstimated", "false");
            fields.put("grossWgt", "11.0");
            fields.put("isGrossWgtEstimated", "false");
            fields.put("cifvalue", "null");
            fields.put("fobvalue", "100.10");
            fields.put("primaryValue", "100.10");
            fields.put("legacyEstimationFlag", "0");
            fields.put("isReported", "true");
            fields.put("isAggregate", "false");
            return fields;
        }
    }
}

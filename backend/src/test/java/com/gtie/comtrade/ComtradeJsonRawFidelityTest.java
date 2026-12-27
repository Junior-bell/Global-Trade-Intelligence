package com.gtie.comtrade;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Boundary-level raw JSON fidelity checks for Unicode and whitespace. */
class ComtradeJsonRawFidelityTest {
    private final ComtradeJsonParser parser = new ComtradeJsonParser();

    @Test
    void preservesLiteralSurrogatePairsAndEscapedStringsInExactRowSlices() {
        String smiling = new String(Character.toChars(0x1F600));
        String cjkExtensionB = new String(Character.toChars(0x20000));
        String musicalSymbol = new String(Character.toChars(0x1D11E));
        String rocket = new String(Character.toChars(0x1F680));
        String bs = String.valueOf((char) 92);

        String literalText = smiling + " " + cjkExtensionB + " " + musicalSymbol;
        String literalJson = "\"" + literalText + "\"";
        String rawEscaped = "\"quote:" + bs + "\""
                + " backslash:" + bs + bs
                + " slash:" + bs + "/"
                + " ctrl:" + bs + "b" + bs + "f" + bs + "n" + bs + "r" + bs + "t"
                + " dash:" + bs + "u2013"
                + " rocket:" + bs + "uD83D" + bs + "uDE80"
                + "\"";
        String expectedEscapedText = "quote:\" backslash:\\ slash:/ ctrl:\b\f\n\r\t dash:\u2013 rocket:" + rocket;

        SyntheticRow row0 = new SyntheticRow()
                .with("reporterDesc", literalJson)
                .with("cmdDesc", rawEscaped)
                .moveToEnd("cmdDesc");
        SyntheticRow row1 = new SyntheticRow()
                .with("motDesc", "\"tail-" + cjkExtensionB + "\"")
                .with("reporterDesc", "\"" + smiling + "-" + musicalSymbol + "\"")
                .moveToEnd("reporterDesc");
        SyntheticRow row2 = new SyntheticRow()
                .with("altQtyUnitAbbr", "\"after-" + rocket + "\"");

        String source = "{\n"
                + "  \"elapsedTime\": \"" + smiling + " 0.01 secs\",\n"
                + "  \"count\": 3,\n"
                + "  \"data\": [\n"
                + "    " + row0.json() + ",\n"
                + "    " + row1.json() + ",\n"
                + "    " + row2.json() + "\n"
                + "  ],\n"
                + "  \"error\": \"\"\n"
                + "}";
        byte[] bytes = source.getBytes(StandardCharsets.UTF_8);

        ComtradePreviewResponse response = parser.parse(bytes);

        // UTF-8 byte length exceeds UTF-16 char length, so byte/char offset mistakes would corrupt slices.
        assertTrue(bytes.length > source.length());
        assertEquals(smiling + " 0.01 secs", response.elapsedTime());
        assertEquals(3, response.count());
        assertEquals(3, response.data().size());

        ComtradeSourceRow first = response.data().get(0);
        assertEquals(row0.json(), first.rawJson());
        assertEquals(literalText, first.reporterDesc());
        assertEquals(expectedEscapedText, first.cmdDesc());
        assertTrue(first.rawJson().contains(literalText));
        assertTrue(first.rawJson().contains(bs + "uD83D" + bs + "uDE80"));
        assertFalse(first.rawJson().contains(rocket));

        ComtradeSourceRow second = response.data().get(1);
        assertEquals(row1.json(), second.rawJson());
        assertEquals(smiling + "-" + musicalSymbol, second.reporterDesc());
        assertEquals("tail-" + cjkExtensionB, second.motDesc());
        assertTrue(second.rawJson().contains(smiling + "-" + musicalSymbol));

        ComtradeSourceRow third = response.data().get(2);
        assertEquals(row2.json(), third.rawJson());
        assertEquals("after-" + rocket, third.altQtyUnitAbbr());

        for (ComtradeSourceRow row : response.data()) {
            assertTrue(row.rawJson().startsWith("{"));
            assertTrue(row.rawJson().endsWith("}"));
        }
    }

    @Test
    void preservesExactWhitespaceBoundariesAndReconstructsTheSourceDataSegment() {
        String smiling = new String(Character.toChars(0x1F600));
        SyntheticRow row0 = new SyntheticRow()
                .with("reporterDesc", "\"pre-" + smiling + "\"")
                .with("cmdDesc", "\"line1\\nline2\\tend\"");
        SyntheticRow row1 = new SyntheticRow();
        String formattedRow0 = row0.json(" : ", ",\r\n\t");

        String source = "{\r\n"
                + "\t\"elapsedTime\" : \"x " + smiling + "\" ,\r\n"
                + "\t\"count\" : 2,\r\n"
                + "\t\"data\" : [\r\n"
                + "\t\t" + formattedRow0 + " ,\r\n"
                + "\t\t" + row1.json() + "\r\n"
                + "\t],\r\n"
                + "\t\"error\" : \"\"\r\n"
                + "}";

        ComtradePreviewResponse response = parser.parse(source.getBytes(StandardCharsets.UTF_8));

        assertEquals("pre-" + smiling, response.data().get(0).reporterDesc());
        assertEquals("line1\nline2\tend", response.data().get(0).cmdDesc());
        assertEquals(formattedRow0, response.data().get(0).rawJson());
        assertEquals(row1.json(), response.data().get(1).rawJson());

        int open = source.indexOf('[');
        int close = source.indexOf(']', open);
        String expectedDataSegment = "\r\n\t\t" + formattedRow0 + " ,\r\n\t\t" + row1.json() + "\r\n\t";
        assertEquals(expectedDataSegment, source.substring(open + 1, close));
        assertEquals(expectedDataSegment,
                "\r\n\t\t" + response.data().get(0).rawJson() + " ,\r\n\t\t"
                        + response.data().get(1).rawJson() + "\r\n\t");
    }

    @Test
    void keepsNestedErrorResponsesDistinctFromMalformedSuccessfulEnvelopes() {
        String rocket = new String(Character.toChars(0x1F680));
        String errorText = "upstream failed " + rocket + " (503)";
        String source = "{\"error\":\"" + errorText + "\",\"details\":"
                + "{\"status\":503,\"items\":[\"a\",{\"retryable\":true,\"note\":\"nested\"}]}}";

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> parser.parse(source.getBytes(StandardCharsets.UTF_8)));

        assertEquals("Comtrade error response: " + errorText, error.getMessage());
        assertFalse(error.getMessage().contains("missing required field"));
        assertFalse(error.getMessage().contains("unknown field"));
        assertFalse(error.getMessage().contains("Invalid Comtrade JSON"));
    }

    private static final class SyntheticRow {
        private final Map<String, String> fields = defaultFields();

        SyntheticRow with(String field, String rawJsonValue) {
            fields.put(field, rawJsonValue);
            return this;
        }

        SyntheticRow moveToEnd(String field) {
            String value = fields.remove(field);
            fields.put(field, value);
            return this;
        }

        String json() {
            return json(":", ",");
        }

        String json(String colon, String separator) {
            return fields.entrySet().stream()
                    .map(entry -> "\"" + entry.getKey() + "\"" + colon + entry.getValue())
                    .collect(Collectors.joining(separator, "{", "}"));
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
            fields.put("cmdCode", "\"854430\"");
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

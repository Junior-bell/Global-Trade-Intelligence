package com.gtie.comtrade;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ComtradeJsonParserTest {
    private final ComtradeJsonParser parser = new ComtradeJsonParser();

    @Test
    void officialFixturesAreByteIdenticalToResearchFiles() {
        assertFixture(ComtradeTestFixtures.PREVIEW_500, 449892, ComtradeTestFixtures.PREVIEW_500_SHA256);
        assertFixture(ComtradeTestFixtures.PREVIEW_854430, 971, ComtradeTestFixtures.PREVIEW_854430_SHA256);
        assertFixture(ComtradeTestFixtures.PREVIEW_WORLD_TOTAL, 959,
                ComtradeTestFixtures.PREVIEW_WORLD_TOTAL_SHA256);
        assertFixture(ComtradeTestFixtures.ERROR_RESPONSE, 66,
                ComtradeTestFixtures.ERROR_RESPONSE_SHA256);
    }

    @Test
    void parsesActual500RowIndiaGermanyPreviewKeepingOrderValuesAndRawJson() {
        byte[] bytes = ComtradeTestFixtures.bytes(ComtradeTestFixtures.PREVIEW_500);
        String sourceText = new String(bytes, StandardCharsets.UTF_8);

        ComtradePreviewResponse response = parser.parse(bytes);

        assertEquals("1.37 secs", response.elapsedTime());
        assertEquals(500, response.count());
        assertEquals("", response.error());
        assertEquals(500, response.data().size());

        ComtradeSourceRow first = response.data().get(0);
        assertEquals("C", first.typeCode());
        assertEquals("A", first.freqCode());
        assertEquals(20220101L, first.refPeriodId());
        assertEquals(2022, first.refYear());
        assertEquals(52, first.refMonth());
        assertEquals("2022", first.period());
        assertEquals("699", first.reporterCode());
        assertEquals("X", first.flowCode());
        assertEquals("276", first.partnerCode());
        assertEquals("0", first.partner2Code());
        assertEquals("H6", first.classificationCode());
        assertEquals("HS", first.classificationSearchCode());
        assertEquals(true, first.isOriginalClassification());
        assertEquals("03", first.cmdCode());
        assertEquals("C00", first.customsCode());
        assertEquals("0", first.mosCode());
        assertEquals("0", first.motCode());
        assertEquals("-1", first.qtyUnitCode());
        assertEquals("-1", first.altQtyUnitCode());
        assertEquals(new BigDecimal("0.0"), first.qty());
        assertEquals(new BigDecimal("0.0"), first.altQty());
        assertEquals(new BigDecimal("0.0"), first.netWgt());
        assertEquals(new BigDecimal("0.0"), first.grossWgt());
        assertEquals(new BigDecimal("57961895.932"), first.fobvalue());
        assertEquals(new BigDecimal("57961895.932"), first.primaryValue());
        assertNull(first.cifvalue());
        assertNull(first.aggrLevel());
        assertNull(first.isLeaf());
        assertEquals(0, first.legacyEstimationFlag());
        assertEquals(false, first.isReported());
        assertEquals(true, first.isAggregate());

        ComtradeSourceRow last = response.data().get(499);
        assertEquals("2506", last.cmdCode());
        assertEquals("8", last.qtyUnitCode());
        assertEquals("-1", last.altQtyUnitCode());
        assertEquals(new BigDecimal("345555.603"), last.qty());
        assertEquals(new BigDecimal("345555.603"), last.netWgt());
        assertEquals(new BigDecimal("81373.774"), last.fobvalue());
        assertEquals(new BigDecimal("81373.774"), last.primaryValue());
        assertEquals(true, last.isQtyEstimated());
        assertEquals(true, last.isNetWgtEstimated());
        assertEquals(6, last.legacyEstimationFlag());
        assertEquals(false, last.isReported());
        assertEquals(true, last.isAggregate());

        // Published aggregates and reported leaves are both retained, never filtered.
        long aggregateRows = response.data().stream().filter(row -> Boolean.TRUE.equals(row.isAggregate())).count();
        long reportedRows = response.data().stream().filter(row -> Boolean.TRUE.equals(row.isReported())).count();
        assertEquals(161L, aggregateRows);
        assertEquals(339L, reportedRows);
        assertEquals(500L, aggregateRows + reportedRows);
        Map<Integer, Long> rowsByCmdLength = response.data().stream()
                .collect(Collectors.groupingBy(row -> row.cmdCode().length(), Collectors.counting()));
        assertEquals(Map.of(2, 23L, 4, 138L, 6, 339L), rowsByCmdLength);
        assertEquals(500L, response.data().stream().map(ComtradeSourceRow::cmdCode).distinct().count());
        assertEquals(List.of("03", "0301", "030111"),
                response.data().subList(0, 3).stream().map(ComtradeSourceRow::cmdCode).toList());

        // Source nulls and unusual estimation/unit values stay attached to their rows.
        assertEquals(1L, response.data().stream().filter(row -> row.netWgt() == null).count());
        assertEquals(500L, response.data().stream().filter(row -> row.cifvalue() == null).count());
        assertEquals(500L, response.data().stream().filter(row -> row.aggrLevel() == null
                && row.isLeaf() == null).count());
        ComtradeSourceRow nullNetWeightRow = response.data().get(484);
        assertEquals("240290", nullNetWeightRow.cmdCode());
        assertEquals("9", nullNetWeightRow.altQtyUnitCode());
        assertEquals(new BigDecimal("0.0"), nullNetWeightRow.qty());
        assertNull(nullNetWeightRow.netWgt());
        assertEquals(new BigDecimal("0.7"), nullNetWeightRow.fobvalue());
        assertEquals(new BigDecimal("0.7"), nullNetWeightRow.primaryValue());
        assertEquals(true, nullNetWeightRow.isReported());
        assertEquals(false, nullNetWeightRow.isAggregate());

        assertEquals(87L, response.data().stream().filter(row -> Boolean.TRUE.equals(row.isQtyEstimated())).count());
        assertEquals(100L, response.data().stream().filter(row -> Boolean.TRUE.equals(row.isNetWgtEstimated())).count());
        assertEquals(0L, response.data().stream().filter(row -> Boolean.TRUE.equals(row.isAltQtyEstimated())).count());
        assertEquals(83L, response.data().stream().filter(row -> row.legacyEstimationFlag() == 6).count());
        assertEquals(396L, response.data().stream().filter(row -> row.legacyEstimationFlag() == 0).count());

        // Each rawJson is the exact original row slice; joining all 500 reproduces the data array.
        int dataStart = sourceText.indexOf("\"data\":[") + "\"data\":[".length();
        int dataEnd = sourceText.lastIndexOf("],\"error\"");
        String joinedRawRows = response.data().stream()
                .map(ComtradeSourceRow::rawJson)
                .collect(Collectors.joining(","));
        assertEquals(sourceText.substring(dataStart, dataEnd), joinedRawRows);

        ComtradeSourceRow rowAtPrefix = response.data().get(1);
        assertEquals("0301", rowAtPrefix.cmdCode());
        assertTrue(rowAtPrefix.rawJson().startsWith("{\"typeCode\":\"C\",\"freqCode\":\"A\""));
        assertTrue(rowAtPrefix.rawJson().contains("\"cmdCode\":\"0301\""));
    }

    @Test
    void parsesTargeted854430RecordWithEveryFieldAndExactRawJson() {
        byte[] bytes = ComtradeTestFixtures.bytes(ComtradeTestFixtures.PREVIEW_854430);
        String sourceText = new String(bytes, StandardCharsets.UTF_8);

        ComtradePreviewResponse response = parser.parse(bytes);

        assertEquals("0.27 secs", response.elapsedTime());
        assertEquals(1, response.count());
        assertEquals("", response.error());
        assertEquals(1, response.data().size());

        ComtradeSourceRow row = response.data().get(0);
        assertEquals("C", row.typeCode());
        assertEquals("A", row.freqCode());
        assertEquals(20220101L, row.refPeriodId());
        assertEquals(2022, row.refYear());
        assertEquals(52, row.refMonth());
        assertEquals("2022", row.period());
        assertEquals("699", row.reporterCode());
        assertNull(row.reporterISO());
        assertNull(row.reporterDesc());
        assertEquals("X", row.flowCode());
        assertNull(row.flowDesc());
        assertEquals("276", row.partnerCode());
        assertNull(row.partnerISO());
        assertNull(row.partnerDesc());
        assertEquals("0", row.partner2Code());
        assertNull(row.partner2ISO());
        assertNull(row.partner2Desc());
        assertEquals("H6", row.classificationCode());
        assertEquals("HS", row.classificationSearchCode());
        assertEquals(true, row.isOriginalClassification());
        assertEquals("854430", row.cmdCode());
        assertNull(row.cmdDesc());
        assertNull(row.aggrLevel());
        assertNull(row.isLeaf());
        assertEquals("C00", row.customsCode());
        assertNull(row.customsDesc());
        assertEquals("0", row.mosCode());
        assertEquals("0", row.motCode());
        assertNull(row.motDesc());
        assertEquals("8", row.qtyUnitCode());
        assertNull(row.qtyUnitAbbr());
        assertEquals(new BigDecimal("519249.998"), row.qty());
        assertEquals(true, row.isQtyEstimated());
        assertEquals("4", row.altQtyUnitCode());
        assertNull(row.altQtyUnitAbbr());
        assertEquals(new BigDecimal("6547165.0"), row.altQty());
        assertEquals(false, row.isAltQtyEstimated());
        assertEquals(new BigDecimal("519249.998"), row.netWgt());
        assertEquals(true, row.isNetWgtEstimated());
        assertEquals(new BigDecimal("0.0"), row.grossWgt());
        assertEquals(false, row.isGrossWgtEstimated());
        assertNull(row.cifvalue());
        assertEquals(new BigDecimal("20162172.559"), row.fobvalue());
        assertEquals(new BigDecimal("20162172.559"), row.primaryValue());
        assertEquals(6, row.legacyEstimationFlag());
        assertEquals(true, row.isReported());
        assertEquals(false, row.isAggregate());

        // BigDecimal.equals checks scale too, so trailing zeroes and three decimals are exact.
        assertEquals(3, row.qty().scale());
        assertEquals(1, row.altQty().scale());
        assertEquals(3, row.fobvalue().scale());

        String expectedRaw = sourceText.substring(
                sourceText.indexOf("\"data\":[") + "\"data\":[".length(),
                sourceText.lastIndexOf("],\"error\""));
        assertEquals(expectedRaw, row.rawJson());
    }

    @Test
    void parsesWorldTotalAggregateAndPreservesItsClassification() {
        byte[] bytes = ComtradeTestFixtures.bytes(ComtradeTestFixtures.PREVIEW_WORLD_TOTAL);
        String sourceText = new String(bytes, StandardCharsets.UTF_8);

        ComtradePreviewResponse response = parser.parse(bytes);

        assertEquals("0.21 secs", response.elapsedTime());
        assertEquals(1, response.count());
        assertEquals("", response.error());
        assertEquals(1, response.data().size());

        ComtradeSourceRow row = response.data().get(0);
        assertEquals("C", row.typeCode());
        assertEquals("A", row.freqCode());
        assertEquals(20220101L, row.refPeriodId());
        assertEquals(2022, row.refYear());
        assertEquals(52, row.refMonth());
        assertEquals("2022", row.period());
        assertEquals("699", row.reporterCode());
        assertNull(row.reporterISO());
        assertNull(row.reporterDesc());
        assertEquals("X", row.flowCode());
        assertNull(row.flowDesc());
        assertEquals("0", row.partnerCode());
        assertNull(row.partnerISO());
        assertNull(row.partnerDesc());
        assertEquals("0", row.partner2Code());
        assertNull(row.partner2ISO());
        assertNull(row.partner2Desc());
        assertEquals("H6", row.classificationCode());
        assertEquals("HS", row.classificationSearchCode());
        assertEquals(true, row.isOriginalClassification());
        assertEquals("TOTAL", row.cmdCode());
        assertNull(row.cmdDesc());
        assertNull(row.aggrLevel());
        assertNull(row.isLeaf());
        assertEquals("C00", row.customsCode());
        assertNull(row.customsDesc());
        assertEquals("0", row.mosCode());
        assertEquals("0", row.motCode());
        assertNull(row.motDesc());
        assertEquals("-1", row.qtyUnitCode());
        assertNull(row.qtyUnitAbbr());
        assertEquals(new BigDecimal("0.0"), row.qty());
        assertEquals(false, row.isQtyEstimated());
        assertEquals("-1", row.altQtyUnitCode());
        assertNull(row.altQtyUnitAbbr());
        assertEquals(new BigDecimal("0.0"), row.altQty());
        assertEquals(false, row.isAltQtyEstimated());
        assertEquals(new BigDecimal("0.0"), row.netWgt());
        assertEquals(true, row.isNetWgtEstimated());
        assertEquals(new BigDecimal("0.0"), row.grossWgt());
        assertEquals(false, row.isGrossWgtEstimated());
        assertNull(row.cifvalue());
        assertEquals(new BigDecimal("452684213646.747"), row.fobvalue());
        assertEquals(new BigDecimal("452684213646.747"), row.primaryValue());
        assertEquals(4, row.legacyEstimationFlag());
        assertEquals(false, row.isReported());
        assertEquals(true, row.isAggregate());

        String expectedRaw = sourceText.substring(
                sourceText.indexOf("\"data\":[") + "\"data\":[".length(),
                sourceText.lastIndexOf("],\"error\""));
        assertEquals(expectedRaw, row.rawJson());
    }

    @Test
    void rejectsActualErrorResponseWithServerMessage() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> parser.parse(ComtradeTestFixtures.bytes(ComtradeTestFixtures.ERROR_RESPONSE)));
        assertEquals("Comtrade error response: Something went wrong. Please try again.", error.getMessage());
    }

    private static void assertFixture(String resource, int expectedSize, String expectedSha256) {
        byte[] bytes = ComtradeTestFixtures.bytes(resource);
        assertEquals(expectedSize, bytes.length, resource);
        assertEquals(expectedSha256, ComtradeTestFixtures.sha256(bytes), resource);
    }
}

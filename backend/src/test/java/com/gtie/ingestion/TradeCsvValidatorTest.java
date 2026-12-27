package com.gtie.ingestion;

import com.gtie.ingestion.TradeCsvValidator.Result;
import com.gtie.ingestion.TradeCsvValidator.ValidRow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static com.gtie.ingestion.TradeCsvValidator.normalizeFlow;
import static com.gtie.ingestion.TradeCsvValidator.normalizeHs;
import static com.gtie.ingestion.ValidatorFixtures.COMM_84;
import static com.gtie.ingestion.ValidatorFixtures.COMM_85;
import static com.gtie.ingestion.ValidatorFixtures.DEU;
import static com.gtie.ingestion.ValidatorFixtures.HS_84;
import static com.gtie.ingestion.ValidatorFixtures.HS_85;
import static com.gtie.ingestion.ValidatorFixtures.IND;
import static com.gtie.ingestion.ValidatorFixtures.WLD;
import static org.junit.jupiter.api.Assertions.*;

class TradeCsvValidatorTest {
    private ValidatorFixtures f;

    @BeforeEach
    void setUp() {
        f = new ValidatorFixtures();
    }

    @Test
    void acceptsValidExportImportAndWorldPartnerRows() {
        Result export = f.validate(f.row("IND", "DEU", "2025", "X", "85", "1,234,567.89", "1200.5", ""));
        assertTrue(export.valid());
        assertTrue(export.issues().isEmpty());
        assertFalse(export.duplicate());
        ValidRow exportRow = export.row();
        assertEquals(IND, exportRow.reporterId());
        assertEquals(DEU, exportRow.partnerId());
        assertFalse(exportRow.partnerWorld());
        assertEquals(2025, exportRow.year());
        assertEquals("EXPORT", exportRow.flow());
        assertEquals("HS2022", exportRow.hsVersion());
        assertEquals(HS_85, exportRow.hsCodeId());
        assertEquals(COMM_85, exportRow.commodityId());
        assertEquals(new BigDecimal("1234567.89"), exportRow.tradeValue());
        assertEquals(new BigDecimal("1200.5"), exportRow.netWeight());
        assertNull(exportRow.quantity());

        Result importRow = f.validate(f.row("DEU", "IND", "2023", "M", "84", "987654321", "", "500"));
        assertTrue(importRow.valid());
        assertEquals(IND, importRow.row().partnerId());
        assertEquals("IMPORT", importRow.row().flow());
        assertEquals(HS_84, importRow.row().hsCodeId());
        assertEquals(COMM_84, importRow.row().commodityId());
        assertNull(importRow.row().netWeight());
        assertEquals(new BigDecimal("500"), importRow.row().quantity());

        Result worldPartner = f.validate(f.row("IND", "WLD", "2021", "EXPORT", "85", "100"));
        assertTrue(worldPartner.valid());
        assertTrue(worldPartner.row().partnerWorld());
        assertEquals(WLD, worldPartner.row().partnerId());
    }

    @Test
    void normalizesFlowsAndHsChapters() {
        assertEquals("EXPORT", normalizeFlow("x"));
        assertEquals("EXPORT", normalizeFlow(" Export "));
        assertEquals("IMPORT", normalizeFlow("M"));
        assertEquals("IMPORT", normalizeFlow("imports"));
        assertNull(normalizeFlow("re"));
        assertEquals("85", normalizeHs(" 85 "));
        assertEquals("05", normalizeHs("5"));
        assertNull(normalizeHs("850"));
        assertNull(normalizeHs("8A"));
        assertNull(normalizeHs(""));
    }

    @Test
    void rejectsUnknownCountriesAndWorldAsReporter() {
        Result unknownReporter = f.validate(f.row("ZZZ", "DEU", "2025", "X", "85", "100"));
        assertFalse(unknownReporter.valid());
        assertEquals(1, unknownReporter.issues().size());
        assertIssue(unknownReporter, "reporter", "UNKNOWN_COUNTRY");

        Result unknownPartner = f.validate(f.row("IND", "ZZZ", "2025", "X", "85", "100"));
        assertFalse(unknownPartner.valid());
        assertEquals(1, unknownPartner.issues().size());
        assertIssue(unknownPartner, "partner", "UNKNOWN_COUNTRY");

        Result bothUnknown = f.validate(f.row("ZZZ", "YYY", "2025", "X", "85", "100"));
        assertFalse(bothUnknown.valid());
        assertEquals(2, bothUnknown.issues().size());

        Result worldReporter = f.validate(f.row("WLD", "DEU", "2025", "X", "85", "100"));
        assertFalse(worldReporter.valid());
        assertEquals(1, worldReporter.issues().size());
        assertIssue(worldReporter, "reporter", "INVALID_REPORTER");
    }

    @Test
    void rejectsYearsOutside2021To2025OrNonNumeric() {
        for (String year : List.of("2020", "2026", "twenty", "")) {
            Result result = f.validate(f.row("IND", "DEU", year, "X", "85", "100"));
            assertFalse(result.valid(), "year=" + year);
            assertEquals(1, result.issues().size(), "year=" + year);
            assertIssue(result, "year", "INVALID_YEAR");
        }
    }

    @Test
    void rejectsMalformedOrUnselectedHsChapters() {
        Result tooLong = f.validate(f.row("IND", "DEU", "2025", "X", "850", "100"));
        assertFalse(tooLong.valid());
        assertEquals(1, tooLong.issues().size());
        assertIssue(tooLong, "hs_code", "INVALID_HS_CODE");

        Result nonNumeric = f.validate(f.row("IND", "DEU", "2025", "X", "8A", "100"));
        assertFalse(nonNumeric.valid());
        assertEquals(1, nonNumeric.issues().size());
        assertIssue(nonNumeric, "hs_code", "INVALID_HS_CODE");

        Result unselected = f.validate(f.row("IND", "DEU", "2025", "X", "99", "100"));
        assertFalse(unselected.valid());
        assertEquals(1, unselected.issues().size());
        assertIssue(unselected, "hs_code", "UNKNOWN_HS_CODE");

        Result paddedSingleDigit = f.validate(f.row("IND", "DEU", "2025", "X", "5", "100"));
        assertFalse(paddedSingleDigit.valid());
        assertEquals(1, paddedSingleDigit.issues().size());
        assertIssue(paddedSingleDigit, "hs_code", "UNKNOWN_HS_CODE");

        Result versionMissing = f.validator.validate(f.row("IND", "DEU", "2025", "X", "85", "100"),
                f.countries, f.commodities, f.hsCodes, "HS2017", f.seenInBatch, r -> false);
        assertFalse(versionMissing.valid());
        assertEquals(1, versionMissing.issues().size());
        assertIssue(versionMissing, "hs_code", "UNKNOWN_HS_CODE");
    }

    @Test
    void flagsDuplicateRecordWithinBatchAsWarning() {
        CsvTradeParser.ParsedRow row = f.row("IND", "DEU", "2025", "X", "85", "100");
        Result first = f.validate(row);
        assertTrue(first.valid());

        Result second = f.validate(row);
        assertFalse(second.valid());
        assertTrue(second.duplicate());
        assertNull(second.row());
        assertEquals(1, second.issues().size());
        assertIssue(second, "record", "DUPLICATE_RECORD");
        assertEquals("WARNING", second.issues().get(0).severity());
    }

    @Test
    void flagsRecordAlreadyPresentInCoreAsWarning() {
        CsvTradeParser.ParsedRow row = f.row("IND", "DEU", "2025", "X", "85", "100");
        Result existing = f.validate(row, r -> r.reporterId() == IND && r.partnerId() == DEU
                && r.year() == 2025 && "EXPORT".equals(r.flow()) && r.commodityId() == COMM_85);

        assertFalse(existing.valid());
        assertTrue(existing.duplicate());
        assertNull(existing.row());
        assertEquals(1, existing.issues().size());
        assertIssue(existing, "record", "DUPLICATE_EXISTING");
        assertEquals("WARNING", existing.issues().get(0).severity());
    }

    private static void assertIssue(Result result, String field, String code) {
        assertTrue(result.issues().stream()
                        .anyMatch(i -> field.equals(i.field()) && code.equals(i.code())),
                () -> "Expected issue " + field + "/" + code + " but was " + result.issues());
    }
}

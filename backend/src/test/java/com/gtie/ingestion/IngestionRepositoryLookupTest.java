package com.gtie.ingestion;

import com.gtie.ingestion.IngestionRepository.CountryRow;
import com.gtie.ingestion.IngestionRepository.HsVersionRow;
import com.gtie.ingestion.TradeCsvValidator.CommodityRef;
import com.gtie.ingestion.TradeCsvValidator.CountryRef;
import com.gtie.ingestion.TradeCsvValidator.Result;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class IngestionRepositoryLookupTest extends RepositoryTestSupport {

    @Test
    void retrievesCountriesAndBuildsValidatorLookupWithoutNumericMapping() {
        List<CountryRow> rows = repository.countries();
        CountryRow india = rows.stream().filter(c -> c.iso3().equals("IND")).findFirst().orElseThrow();
        assertEquals("356", india.m49Code());
        assertEquals("India", india.name());
        assertFalse(india.world());

        CountryRow world = rows.stream().filter(c -> c.iso3().equals("WLD")).findFirst().orElseThrow();
        assertEquals("0", world.m49Code());
        assertTrue(world.world());

        Map<String, CountryRef> lookup = repository.countryLookup();
        CountryRef indiaRef = lookup.get("IND");
        assertNotNull(indiaRef);
        assertEquals(india.id(), indiaRef.id());
        assertEquals("IND", indiaRef.iso3());
        assertFalse(indiaRef.world());
        assertEquals(indiaRef, lookup.get("NAME:india"));
        assertTrue(lookup.get("WLD").world());
        assertNotNull(lookup.get("NAME:türkiye"));

        // m49_code is retrieved, but UN Comtrade numeric source codes are unresolved.
        // The validator lookup must not silently expose numeric values as country matches.
        assertNull(lookup.get("356"));
        assertNull(lookup.get("0"));
    }

    @Test
    void retrievesHsVersionsSelectedChaptersAndVersionedHsCodeIds() {
        List<HsVersionRow> versions = repository.hsVersions();
        assertEquals(2, versions.size());
        HsVersionRow hs2017 = versions.stream().filter(v -> v.code().equals("HS2017")).findFirst().orElseThrow();
        assertEquals(2017, hs2017.effectiveFrom());
        assertEquals(2021, hs2017.effectiveTo());
        HsVersionRow hs2022 = versions.stream().filter(v -> v.code().equals("HS2022")).findFirst().orElseThrow();
        assertEquals(2022, hs2022.effectiveFrom());
        assertEquals(2027, hs2022.effectiveTo());
        assertNotNull(hs2022.name());

        Map<String, CommodityRef> commodities = repository.commodityLookup();
        assertEquals(20, commodities.size());
        assertNotNull(commodities.get("85"));
        assertEquals("85", commodities.get("85").code());
        assertNull(commodities.get("99"));

        Map<String, Long> hsCodes = repository.hsCodeLookup();
        assertEquals(40, hsCodes.size());
        Long chapter85Hs2022 = hsCodes.get("HS2022|85");
        Long chapter85Hs2017 = hsCodes.get("HS2017|85");
        assertNotNull(chapter85Hs2022);
        assertNotNull(chapter85Hs2017);
        assertNotEquals(chapter85Hs2022, chapter85Hs2017);
        assertEquals(chapter85Hs2022, jdbc.sql(
                        "SELECT id FROM core.hs_code WHERE version_code = 'HS2022' AND code = '85' AND level = 2")
                .query(Long.class).single());
        assertNull(hsCodes.get("HS2022|99"));
        assertNull(hsCodes.get("HS1996|85"));
        assertNull(hsCodes.get("85"));
    }

    @Test
    void lookupMapsWorkWithValidatorAndFlagMissingLookupData() {
        TradeCsvValidator validator = new TradeCsvValidator();
        Map<String, CountryRef> countries = repository.countryLookup();
        Map<String, CommodityRef> commodities = repository.commodityLookup();
        Map<String, Long> hsCodes = repository.hsCodeLookup();

        var validParsed = new CsvTradeParser.ParsedRow(1, "IND", "DEU", "2025", "X", "85", "100", "", "", "{}");
        Result valid = validator.validate(validParsed, countries, commodities, hsCodes, "HS2022",
                new HashSet<>(), repository::existsInCore);
        assertTrue(valid.valid(), () -> "issues=" + valid.issues());
        assertEquals(countries.get("IND").id(), valid.row().reporterId());
        assertEquals(countries.get("DEU").id(), valid.row().partnerId());
        assertEquals(hsCodes.get("HS2022|85"), valid.row().hsCodeId());
        assertEquals(commodities.get("85").id(), valid.row().commodityId());

        // India M49 356 / World 0 must not silently resolve via the numeric source value.
        var numericReporter = new CsvTradeParser.ParsedRow(2, "356", "DEU", "2025", "X", "85", "100", "", "", "{}");
        Result numeric = validator.validate(numericReporter, countries, commodities, hsCodes, "HS2022",
                new HashSet<>(), repository::existsInCore);
        assertFalse(numeric.valid());
        assertTrue(hasIssue(numeric, "reporter", "UNKNOWN_COUNTRY"));

        var unknownCountry = new CsvTradeParser.ParsedRow(3, "IND", "ZZZ", "2025", "X", "85", "100", "", "", "{}");
        Result missingCountry = validator.validate(unknownCountry, countries, commodities, hsCodes, "HS2022",
                new HashSet<>(), repository::existsInCore);
        assertFalse(missingCountry.valid());
        assertTrue(hasIssue(missingCountry, "partner", "UNKNOWN_COUNTRY"));

        var unselectedChapter = new CsvTradeParser.ParsedRow(4, "IND", "DEU", "2025", "X", "99", "100", "", "", "{}");
        Result missingChapter = validator.validate(unselectedChapter, countries, commodities, hsCodes, "HS2022",
                new HashSet<>(), repository::existsInCore);
        assertFalse(missingChapter.valid());
        assertTrue(hasIssue(missingChapter, "hs_code", "UNKNOWN_HS_CODE"));

        var missingVersion = new CsvTradeParser.ParsedRow(5, "IND", "DEU", "2025", "X", "85", "100", "", "", "{}");
        Result versionResult = validator.validate(missingVersion, countries, commodities, hsCodes, "HS1996",
                new HashSet<>(), repository::existsInCore);
        assertFalse(versionResult.valid());
        assertTrue(hasIssue(versionResult, "hs_code", "UNKNOWN_HS_CODE"));
    }

    private static boolean hasIssue(Result result, String field, String code) {
        return result.issues().stream().anyMatch(i -> field.equals(i.field()) && code.equals(i.code()));
    }
}

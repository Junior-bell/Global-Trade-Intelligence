package com.gtie.reference;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReferenceValidityTest {
    private static ReferenceEntry entry(LocalDate effective, LocalDate expiry) {
        return new ReferenceEntry(1, "999", "Test", "Test", null, null, "IND",
                effective, expiry, false);
    }

    @Test
    void treatsEffectiveAndExpiryDatesAsInclusiveCalendarDates() {
        ReferenceEntry bounded = entry(LocalDate.of(1974, 1, 1), LocalDate.of(1974, 12, 31));

        assertTrue(bounded.validOn(LocalDate.of(1974, 1, 1)));
        assertTrue(bounded.validOn(LocalDate.of(1974, 12, 31)));
        assertFalse(bounded.validOn(LocalDate.of(1973, 12, 31)));
        assertFalse(bounded.validOn(LocalDate.of(1975, 1, 1)));

        ReferenceEntry openEnded = entry(LocalDate.of(1975, 1, 1), null);
        assertFalse(openEnded.validOn(LocalDate.of(1974, 12, 31)));
        assertTrue(openEnded.validOn(LocalDate.of(1975, 1, 1)));
        assertTrue(openEnded.validOn(LocalDate.of(2099, 12, 31)));
    }

    @Test
    void requiresFullYearCoverageAndDistinguishesPartialYears() {
        assertEquals(ReferenceValidity.FULL_YEAR,
                entry(LocalDate.of(2022, 1, 1), LocalDate.of(2022, 12, 31)).validityForYear(2022));
        assertEquals(ReferenceValidity.PARTIAL_YEAR,
                entry(LocalDate.of(2022, 1, 2), LocalDate.of(2022, 12, 31)).validityForYear(2022));
        assertEquals(ReferenceValidity.PARTIAL_YEAR,
                entry(LocalDate.of(2022, 1, 1), LocalDate.of(2022, 6, 30)).validityForYear(2022));
        assertEquals(ReferenceValidity.PARTIAL_YEAR,
                entry(LocalDate.of(2022, 6, 30), null).validityForYear(2022));
        assertEquals(ReferenceValidity.NOT_YET_EFFECTIVE,
                entry(LocalDate.of(2023, 1, 1), null).validityForYear(2022));
        assertEquals(ReferenceValidity.EXPIRED,
                entry(LocalDate.of(1900, 1, 1), LocalDate.of(2021, 12, 31)).validityForYear(2022));
    }

    @Test
    void verifiesOfficialIndiaAndGermanyDateTransitions() {
        ReferenceJsonParser parser = new ReferenceJsonParser(new ObjectMapper());
        var reporters = parser.parseReporters(OfficialReferenceFixtures.reportersBytes());

        ReferenceEntry india1974 = reporters.stream().filter(e -> e.externalCode().equals("356")).findFirst().orElseThrow();
        ReferenceEntry india1975 = reporters.stream().filter(e -> e.externalCode().equals("699")).findFirst().orElseThrow();
        ReferenceEntry germany1990 = reporters.stream().filter(e -> e.externalCode().equals("280")).findFirst().orElseThrow();
        ReferenceEntry germany1991 = reporters.stream().filter(e -> e.externalCode().equals("276")).findFirst().orElseThrow();

        assertEquals(ReferenceValidity.FULL_YEAR, india1974.validityForYear(1974));
        assertEquals(ReferenceValidity.EXPIRED, india1974.validityForYear(1975));
        assertEquals(ReferenceValidity.NOT_YET_EFFECTIVE, india1975.validityForYear(1974));
        assertEquals(ReferenceValidity.FULL_YEAR, india1975.validityForYear(1975));
        assertEquals(ReferenceValidity.FULL_YEAR, germany1990.validityForYear(1990));
        assertEquals(ReferenceValidity.EXPIRED, germany1990.validityForYear(1991));
        assertEquals(ReferenceValidity.NOT_YET_EFFECTIVE, germany1991.validityForYear(1990));
        assertEquals(ReferenceValidity.FULL_YEAR, germany1991.validityForYear(1991));
        assertEquals(ReferenceValidity.FULL_YEAR, germany1991.validityForYear(2022));
    }
}

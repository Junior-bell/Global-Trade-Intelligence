package com.gtie.reference;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReferenceJsonParserTest {
    private final ReferenceJsonParser parser = new ReferenceJsonParser(new ObjectMapper());

    @Test
    void parsesOfficialReporterFixtureAndPreservesExactFields() {
        List<ReferenceEntry> reporters = parser.parseReporters(OfficialReferenceFixtures.reportersBytes());

        assertEquals(256, reporters.size());
        ReferenceEntry india = reporters.stream().filter(e -> e.externalCode().equals("699")).findFirst().orElseThrow();
        assertEquals(699, india.sourceEntryId());
        assertEquals("India", india.officialText());
        assertEquals("India", india.officialDescription());
        assertEquals("India", india.officialNote());
        assertEquals("IN", india.isoAlpha2());
        assertEquals("IND", india.isoAlpha3());
        assertEquals(LocalDate.of(1975, 1, 1), india.effectiveDate());
        assertNull(india.expiryDate());
        assertFalse(india.isGroup());

        ReferenceEntry oldIndia = reporters.stream().filter(e -> e.externalCode().equals("356")).findFirst().orElseThrow();
        assertEquals(LocalDate.of(1900, 1, 1), oldIndia.effectiveDate());
        assertEquals(LocalDate.of(1974, 12, 31), oldIndia.expiryDate());
        assertEquals("India, excluding Sikkim", oldIndia.officialNote());

        ReferenceEntry frenchGuiana = reporters.stream().filter(e -> e.externalCode().equals("254")).findFirst().orElseThrow();
        assertEquals(LocalDate.of(1996, 12, 31), frenchGuiana.expiryDate(),
                "expiry timestamp T23:59:00 must normalise to its calendar date");

        ReferenceEntry group = reporters.stream().filter(e -> e.externalCode().equals("490")).findFirst().orElseThrow();
        assertTrue(group.isGroup());
        assertNull(group.isoAlpha2());
        assertEquals("S19", group.isoAlpha3());
    }

    @Test
    void parsesOfficialPartnerFixtureIncludingWorldAndSpecialCodes() {
        List<ReferenceEntry> partners = parser.parsePartners(OfficialReferenceFixtures.partnersBytes());

        assertEquals(310, partners.size());
        ReferenceEntry world = partners.stream().filter(e -> e.externalCode().equals("0")).findFirst().orElseThrow();
        assertEquals(0, world.sourceEntryId());
        assertEquals("World", world.officialText());
        assertEquals("World", world.officialDescription());
        assertEquals("World", world.officialNote());
        assertNull(world.isoAlpha2());
        assertEquals("W00", world.isoAlpha3());
        assertEquals(LocalDate.of(1901, 1, 1), world.effectiveDate());
        assertNull(world.expiryDate());
        assertTrue(world.isGroup());

        ReferenceEntry germany = partners.stream().filter(e -> e.externalCode().equals("276")).findFirst().orElseThrow();
        assertEquals("Germany", germany.officialDescription());
        assertEquals("DEU", germany.isoAlpha3());
        assertEquals(LocalDate.of(1991, 1, 1), germany.effectiveDate());

        ReferenceEntry special = partners.stream().filter(e -> e.externalCode().equals("899")).findFirst().orElseThrow();
        assertEquals("_X ", special.isoAlpha3(), "official ISO field must be preserved without trimming");
        assertNull(special.isoAlpha2());
        assertEquals("Areas, not elsewhere specified", special.officialNote());
    }

    @Test
    void rejectsWrongLayoutDuplicateCodesAndInvalidDates() {
        IllegalArgumentException partnerLayout = assertThrows(IllegalArgumentException.class,
                () -> parser.parsePartners(OfficialReferenceFixtures.reportersBytes()));
        assertTrue(partnerLayout.getMessage().contains("PartnerCode"));

        byte[] duplicate = """
                {"results": [
                  {"id": 1, "text": "A", "reporterCode": 123, "reporterDesc": "A",
                   "reporterCodeIsoAlpha3": "AAA", "entryEffectiveDate": "2000-01-01T00:00:00", "isGroup": false},
                  {"id": 2, "text": "B", "reporterCode": 123, "reporterDesc": "B",
                   "reporterCodeIsoAlpha3": "BBB", "entryEffectiveDate": "2000-01-01T00:00:00", "isGroup": false}
                ]}
                """.getBytes(StandardCharsets.UTF_8);
        IllegalArgumentException duplicateError = assertThrows(IllegalArgumentException.class,
                () -> parser.parseReporters(duplicate));
        assertTrue(duplicateError.getMessage().contains("duplicate external code 123"));

        byte[] badRange = """
                {"results": [
                  {"id": 1, "text": "A", "reporterCode": 123, "reporterDesc": "A",
                   "reporterCodeIsoAlpha3": "AAA", "entryEffectiveDate": "2000-01-01T00:00:00",
                   "entryExpiredDate": "1999-12-31T00:00:00", "isGroup": false}
                ]}
                """.getBytes(StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class, () -> parser.parseReporters(badRange));

        assertThrows(IllegalArgumentException.class, () -> parser.parseReporters("{}".getBytes(StandardCharsets.UTF_8)));
        assertThrows(IllegalArgumentException.class, () -> parser.parseReporters("{".getBytes(StandardCharsets.UTF_8)));
        assertThrows(IllegalArgumentException.class, () -> parser.parseReporters(null));
    }
}

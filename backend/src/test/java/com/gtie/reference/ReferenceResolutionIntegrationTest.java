package com.gtie.reference;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReferenceResolutionIntegrationTest extends ReferenceIntegrationTestSupport {
    @Test
    void resolvesReporterByExactExternalCodeAndFullYearIso3Mapping() {
        ReferenceLoadResult snapshot = loadOfficialReporters();

        ReferenceResolution india = reporterResolver.resolveForYear("699", 2022);
        assertTrue(india.resolved());
        assertEquals(ReferenceType.REPORTER, india.referenceType());
        assertEquals("699", india.externalCode());
        assertEquals(countryId("IND"), india.countryId().longValue());
        assertEquals("IND", india.countryIso3());
        assertNull(india.issueCode());
        assertEquals(snapshot.snapshotId(), india.snapshotId());
        assertEquals(OfficialReferenceFixtures.REPORTERS_SHA256, india.snapshotChecksumSha256());
        assertNotNull(india.entry());
        assertEquals("India", india.entry().officialDescription());
        assertEquals("356", jdbc.sql("SELECT m49_code FROM core.country WHERE iso3 = 'IND'")
                .query(String.class).single(), "mapping must not equate reporter code with M49");

        ReferenceResolution notYet = reporterResolver.resolveForYear("699", 1974);
        assertUnresolved(notYet, ReferenceIssues.NOT_YET_EFFECTIVE);
        assertNotNull(notYet.entry());
        assertEquals(snapshot.snapshotId(), notYet.snapshotId());

        ReferenceResolution oldIndia1974 = reporterResolver.resolveForYear("356", 1974);
        assertTrue(oldIndia1974.resolved());
        assertEquals(countryId("IND"), oldIndia1974.countryId().longValue());
        assertUnresolved(reporterResolver.resolveForYear("356", 1975), ReferenceIssues.EXPIRED);

        assertUnresolved(reporterResolver.resolveForYear("280", 1991), ReferenceIssues.EXPIRED);
        ReferenceResolution germany1990 = reporterResolver.resolveForYear("280", 1990);
        assertTrue(germany1990.resolved());
        assertEquals(countryId("DEU"), germany1990.countryId().longValue());
        assertUnresolved(reporterResolver.resolveForYear("276", 1990), ReferenceIssues.NOT_YET_EFFECTIVE);
        ReferenceResolution germany2022 = reporterResolver.resolveForYear("276", 2022);
        assertTrue(germany2022.resolved());
        assertEquals(countryId("DEU"), germany2022.countryId().longValue());

        ReferenceResolution group = reporterResolver.resolveForYear("97", 2022);
        assertUnresolved(group, ReferenceIssues.GROUP_UNMAPPED);
        assertNotNull(group.entry());
        assertTrue(group.entry().isGroup());

        ReferenceResolution unknown = reporterResolver.resolveForYear("12345", 2022);
        assertUnresolved(unknown, ReferenceIssues.UNKNOWN_CODE);
        assertNull(unknown.entry());
        assertEquals(snapshot.snapshotId(), unknown.snapshotId());

        assertUnresolved(reporterResolver.resolveForYear("0", 2022), ReferenceIssues.UNKNOWN_CODE);

        assertTrue(reporterResolver.resolveOnDate("356", LocalDate.of(1974, 12, 31)).resolved());
        assertUnresolved(reporterResolver.resolveOnDate("356", LocalDate.of(1975, 1, 1)),
                ReferenceIssues.EXPIRED);
        assertUnresolved(reporterResolver.resolveOnDate("699", LocalDate.of(1974, 12, 31)),
                ReferenceIssues.NOT_YET_EFFECTIVE);
        ReferenceResolution onDate = reporterResolver.resolveOnDate("699", LocalDate.of(1975, 1, 1));
        assertTrue(onDate.resolved());
        assertEquals(countryId("IND"), onDate.countryId().longValue());

        ReferenceResolution blank = reporterResolver.resolveForYear(" ", 2022);
        assertUnresolved(blank, ReferenceIssues.INVALID_CODE);
        assertNull(blank.snapshotId());
        ReferenceResolution nullCode = reporterResolver.resolveForYear(null, 2022);
        assertUnresolved(nullCode, ReferenceIssues.INVALID_CODE);
        assertNull(nullCode.countryId());
    }

    @Test
    void reportsPartialYearIssueSeparatelyAndResolvesDateBoundaries() {
        byte[] json = reportersJson(
                reporterEntry(999, "IND", "2022-06-30", null),
                reporterEntry(998, "DEU", "2020-01-01", "2022-06-30"),
                reporterEntry(997, "FRA", "2022-01-01", "2022-12-31"));
        ReferenceLoadResult loaded = loader.loadReporters(json, OfficialReferenceFixtures.REPORTERS_SOURCE);
        assertEquals(3, loaded.entryCount());

        ReferenceResolution startsMidYear = reporterResolver.resolveForYear("999", 2022);
        assertUnresolved(startsMidYear, ReferenceIssues.PARTIAL_YEAR);
        assertNotNull(startsMidYear.entry());
        ReferenceResolution endsMidYear = reporterResolver.resolveForYear("998", 2022);
        assertUnresolved(endsMidYear, ReferenceIssues.PARTIAL_YEAR);
        assertNotNull(endsMidYear.entry());

        ReferenceResolution fullYear = reporterResolver.resolveForYear("997", 2022);
        assertTrue(fullYear.resolved());
        assertEquals(countryId("FRA"), fullYear.countryId().longValue());

        ReferenceResolution expiryBoundary = reporterResolver.resolveOnDate("998", LocalDate.of(2022, 6, 30));
        assertTrue(expiryBoundary.resolved());
        assertEquals(countryId("DEU"), expiryBoundary.countryId().longValue());
        assertUnresolved(reporterResolver.resolveOnDate("998", LocalDate.of(2022, 7, 1)),
                ReferenceIssues.EXPIRED);
        assertUnresolved(reporterResolver.resolveOnDate("999", LocalDate.of(2022, 6, 29)),
                ReferenceIssues.NOT_YET_EFFECTIVE);
        ReferenceResolution startBoundary = reporterResolver.resolveOnDate("999", LocalDate.of(2022, 6, 30));
        assertTrue(startBoundary.resolved());
        assertEquals(countryId("IND"), startBoundary.countryId().longValue());
    }

    @Test
    void resolvesExplicitWorldPartnerAndFailsClosedForAliasesAndSpecialCodes() {
        ReferenceLoadResult snapshot = loadOfficialPartners();

        ReferenceResolution world = partnerResolver.resolveForYear("0", 2022);
        assertTrue(world.resolved());
        assertEquals(ReferenceType.PARTNER, world.referenceType());
        assertEquals("0", world.externalCode());
        assertEquals(countryId("WLD"), world.countryId().longValue());
        assertEquals("WLD", world.countryIso3());
        assertNull(world.issueCode());
        assertEquals(snapshot.snapshotId(), world.snapshotId());
        assertEquals(OfficialReferenceFixtures.PARTNERS_SHA256, world.snapshotChecksumSha256());
        assertNotNull(world.entry());
        assertEquals("W00", world.entry().isoAlpha3());
        assertTrue(world.entry().isGroup());

        assertTrue(partnerResolver.resolveOnDate("0", LocalDate.of(1901, 1, 1)).resolved());
        assertUnresolved(partnerResolver.resolveOnDate("0", LocalDate.of(1900, 12, 31)),
                ReferenceIssues.NOT_YET_EFFECTIVE);
        assertUnresolved(partnerResolver.resolveForYear("0", 1900), ReferenceIssues.NOT_YET_EFFECTIVE);

        ReferenceResolution germany = partnerResolver.resolveForYear("276", 2022);
        assertTrue(germany.resolved());
        assertEquals(countryId("DEU"), germany.countryId().longValue());
        ReferenceResolution india = partnerResolver.resolveForYear("699", 2022);
        assertTrue(india.resolved());
        assertEquals(countryId("IND"), india.countryId().longValue());
        ReferenceResolution oldIndia = partnerResolver.resolveForYear("356", 1974);
        assertTrue(oldIndia.resolved());
        assertEquals(countryId("IND"), oldIndia.countryId().longValue());
        assertUnresolved(partnerResolver.resolveForYear("356", 1975), ReferenceIssues.EXPIRED);

        Map<String, String> aliases = Map.of(
                "250", "FRA", "251", "FRA",
                "578", "NOR", "579", "NOR",
                "756", "CHE", "757", "CHE",
                "840", "USA", "842", "USA");
        for (Map.Entry<String, String> alias : aliases.entrySet()) {
            ReferenceResolution result = partnerResolver.resolveForYear(alias.getKey(), 2022);
            assertUnresolved(result, ReferenceIssues.ISO3_AMBIGUOUS);
            assertNotNull(result.entry());
            assertEquals(alias.getValue(), result.entry().isoAlpha3(), "alias " + alias.getKey());
            assertEquals(snapshot.snapshotId(), result.snapshotId(), "alias " + alias.getKey());
        }
        assertUnresolved(partnerResolver.resolveOnDate("250", LocalDate.of(2022, 1, 1)),
                ReferenceIssues.ISO3_AMBIGUOUS);

        Map<String, String> specialCodes = Map.of(
                "899", "_X ", "80", "ATB", "536", "NTZ", "849", "PUS");
        for (Map.Entry<String, String> special : specialCodes.entrySet()) {
            ReferenceResolution result = partnerResolver.resolveForYear(special.getKey(), 2022);
            assertUnresolved(result, ReferenceIssues.ISO3_UNMAPPED);
            assertNotNull(result.entry());
            assertEquals(special.getValue(), result.entry().isoAlpha3(), "special " + special.getKey());
        }

        ReferenceResolution unknown = partnerResolver.resolveForYear("12345", 2022);
        assertUnresolved(unknown, ReferenceIssues.UNKNOWN_CODE);
        assertNull(unknown.entry());
    }

    @Test
    void failsClosedWhenNoReferenceSnapshotHasBeenLoaded() {
        ReferenceResolution reporter = reporterResolver.resolveForYear("699", 2022);
        assertUnresolved(reporter, ReferenceIssues.SNAPSHOT_MISSING);
        assertNull(reporter.snapshotId());
        assertNull(reporter.entry());

        ReferenceResolution partner = partnerResolver.resolveForYear("0", 2022);
        assertUnresolved(partner, ReferenceIssues.SNAPSHOT_MISSING);
        assertNull(partner.snapshotId());
        assertNull(partner.entry());

        ReferenceResolution partnerDate = partnerResolver.resolveOnDate("0", LocalDate.of(2022, 1, 1));
        assertUnresolved(partnerDate, ReferenceIssues.SNAPSHOT_MISSING);
    }

    private static void assertUnresolved(ReferenceResolution result, String expectedIssue) {
        assertFalse(result.resolved());
        assertNull(result.countryId());
        assertNull(result.countryIso3());
        assertEquals(expectedIssue, result.issueCode());
    }

    private static byte[] reportersJson(String... entries) {
        return ("{\"results\":[" + String.join(",", entries) + "]}")
                .getBytes(StandardCharsets.UTF_8);
    }

    private static String reporterEntry(int code, String isoAlpha3, String effective, String expiry) {
        String expiryField = expiry == null ? "" : ",\"entryExpiredDate\":\"" + expiry + "T23:59:59\"";
        return """
                {"id":%d,"text":"Test %d","reporterCode":%d,"reporterDesc":"Test %d","reporterNote":null,
                 "reporterCodeIsoAlpha2":null,"reporterCodeIsoAlpha3":"%s",
                 "entryEffectiveDate":"%sT00:00:00"%s,"isGroup":false}
                """.formatted(code, code, code, code, isoAlpha3, effective, expiryField);
    }
}

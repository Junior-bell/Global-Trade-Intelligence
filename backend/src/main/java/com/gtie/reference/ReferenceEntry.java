package com.gtie.reference;

import java.time.LocalDate;

/**
 * One official reporter or partner reference row. Fields mirror the source
 * names and preserve values exactly, including nullable ISO alpha-2 and notes.
 */
public record ReferenceEntry(
        int sourceEntryId,
        String externalCode,
        String officialText,
        String officialDescription,
        String officialNote,
        String isoAlpha2,
        String isoAlpha3,
        LocalDate effectiveDate,
        LocalDate expiryDate,
        boolean isGroup
) {
    public ReferenceEntry {
        if (externalCode == null || externalCode.isBlank()) {
            throw new IllegalArgumentException("externalCode is required");
        }
        if (officialText == null || officialDescription == null) {
            throw new IllegalArgumentException("official text and description are required");
        }
        if (isoAlpha3 == null) {
            throw new IllegalArgumentException("isoAlpha3 must be present as a string (nullable ISO2 is allowed)");
        }
        if (effectiveDate == null) {
            throw new IllegalArgumentException("effectiveDate is required");
        }
        if (expiryDate != null && expiryDate.isBefore(effectiveDate)) {
            throw new IllegalArgumentException("expiryDate cannot be before effectiveDate");
        }
    }

    /** Inclusive on both ends: effectiveDate <= date <= expiryDate (or open-ended). */
    public boolean validOn(LocalDate date) {
        return !date.isBefore(effectiveDate)
                && (expiryDate == null || !date.isAfter(expiryDate));
    }

    /**
     * Classifies the entry against a complete calendar year. Only FULL_YEAR
     * entries are usable for an annual observation under the approved policy.
     */
    public ReferenceValidity validityForYear(int year) {
        LocalDate yearStart = LocalDate.of(year, 1, 1);
        LocalDate yearEnd = LocalDate.of(year, 12, 31);
        boolean coversFullYear = !effectiveDate.isAfter(yearStart)
                && (expiryDate == null || !expiryDate.isBefore(yearEnd));
        if (coversFullYear) {
            return ReferenceValidity.FULL_YEAR;
        }
        boolean overlapsYear = !effectiveDate.isAfter(yearEnd)
                && (expiryDate == null || !expiryDate.isBefore(yearStart));
        if (overlapsYear) {
            return ReferenceValidity.PARTIAL_YEAR;
        }
        return effectiveDate.isAfter(yearEnd)
                ? ReferenceValidity.NOT_YET_EFFECTIVE
                : ReferenceValidity.EXPIRED;
    }
}

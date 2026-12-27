package com.gtie.reference;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/** Shared fail-closed reference resolution flow for separate reporter and partner resolvers. */
abstract class AbstractReferenceResolver {
    protected final ReferenceRepository repository;
    private final ReferenceType referenceType;

    protected AbstractReferenceResolver(ReferenceRepository repository, ReferenceType referenceType) {
        this.repository = repository;
        this.referenceType = referenceType;
    }

    protected ReferenceResolution resolveForYearInternal(String code, int year) {
        if (code == null || code.isBlank()) {
            return ReferenceResolution.unresolved(referenceType, code, null, ReferenceIssues.INVALID_CODE, null);
        }
        Optional<ReferenceRepository.SnapshotInfo> snapshotOpt = repository.findLatestSnapshot(referenceType);
        if (snapshotOpt.isEmpty()) {
            return ReferenceResolution.unresolved(referenceType, code, null,
                    ReferenceIssues.SNAPSHOT_MISSING, null);
        }
        ReferenceRepository.SnapshotInfo snapshot = snapshotOpt.get();
        Optional<ReferenceEntry> entryOpt = findEntry(snapshot.id(), code);
        if (entryOpt.isEmpty()) {
            return ReferenceResolution.unresolved(referenceType, code, snapshot,
                    ReferenceIssues.UNKNOWN_CODE, null);
        }
        ReferenceEntry entry = entryOpt.get();
        String validityIssue = switch (entry.validityForYear(year)) {
            case FULL_YEAR -> null;
            case PARTIAL_YEAR -> ReferenceIssues.PARTIAL_YEAR;
            case NOT_YET_EFFECTIVE -> ReferenceIssues.NOT_YET_EFFECTIVE;
            case EXPIRED -> ReferenceIssues.EXPIRED;
        };
        if (validityIssue != null) {
            return ReferenceResolution.unresolved(referenceType, code, snapshot, validityIssue, entry);
        }
        return resolveValidEntryForYear(snapshot, entry, year);
    }

    protected ReferenceResolution resolveOnDateInternal(String code, LocalDate date) {
        if (date == null) {
            throw new IllegalArgumentException("date is required");
        }
        if (code == null || code.isBlank()) {
            return ReferenceResolution.unresolved(referenceType, code, null, ReferenceIssues.INVALID_CODE, null);
        }
        Optional<ReferenceRepository.SnapshotInfo> snapshotOpt = repository.findLatestSnapshot(referenceType);
        if (snapshotOpt.isEmpty()) {
            return ReferenceResolution.unresolved(referenceType, code, null,
                    ReferenceIssues.SNAPSHOT_MISSING, null);
        }
        ReferenceRepository.SnapshotInfo snapshot = snapshotOpt.get();
        Optional<ReferenceEntry> entryOpt = findEntry(snapshot.id(), code);
        if (entryOpt.isEmpty()) {
            return ReferenceResolution.unresolved(referenceType, code, snapshot,
                    ReferenceIssues.UNKNOWN_CODE, null);
        }
        ReferenceEntry entry = entryOpt.get();
        if (date.isBefore(entry.effectiveDate())) {
            return ReferenceResolution.unresolved(referenceType, code, snapshot,
                    ReferenceIssues.NOT_YET_EFFECTIVE, entry);
        }
        if (entry.expiryDate() != null && date.isAfter(entry.expiryDate())) {
            return ReferenceResolution.unresolved(referenceType, code, snapshot,
                    ReferenceIssues.EXPIRED, entry);
        }
        return resolveValidEntryOnDate(snapshot, entry, date);
    }

    protected ReferenceResolution resolveByIso3(ReferenceRepository.SnapshotInfo snapshot, ReferenceEntry entry,
                                                Predicate<ReferenceEntry> activeSibling) {
        Optional<ReferenceRepository.CountryTarget> country = repository.findCountryByIso3(entry.isoAlpha3());
        if (country.isEmpty()) {
            return ReferenceResolution.unresolved(referenceType, entry.externalCode(), snapshot,
                    ReferenceIssues.ISO3_UNMAPPED, entry);
        }
        boolean ambiguous = findOtherEntriesByIso3(snapshot.id(), entry.isoAlpha3(), entry.externalCode()).stream()
                .anyMatch(peer -> !peer.isGroup() && activeSibling.test(peer));
        if (ambiguous) {
            return ReferenceResolution.unresolved(referenceType, entry.externalCode(), snapshot,
                    ReferenceIssues.ISO3_AMBIGUOUS, entry);
        }
        return ReferenceResolution.resolved(referenceType, entry.externalCode(), snapshot,
                country.get().id(), country.get().iso3(), entry);
    }

    protected ReferenceResolution unmappedGroup(ReferenceRepository.SnapshotInfo snapshot, ReferenceEntry entry) {
        return ReferenceResolution.unresolved(referenceType, entry.externalCode(), snapshot,
                ReferenceIssues.GROUP_UNMAPPED, entry);
    }

    protected abstract Optional<ReferenceEntry> findEntry(long snapshotId, String code);

    protected abstract List<ReferenceEntry> findOtherEntriesByIso3(long snapshotId, String isoAlpha3,
                                                                   String excludingCode);

    protected abstract ReferenceResolution resolveValidEntryForYear(
            ReferenceRepository.SnapshotInfo snapshot, ReferenceEntry entry, int year);

    protected abstract ReferenceResolution resolveValidEntryOnDate(
            ReferenceRepository.SnapshotInfo snapshot, ReferenceEntry entry, LocalDate date);
}

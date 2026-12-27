package com.gtie.reference;

import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** Resolves official reporter references; groups and unmapped ISO codes fail closed. */
@Service
public class ReporterReferenceResolver extends AbstractReferenceResolver {
    public ReporterReferenceResolver(ReferenceRepository repository) {
        super(repository, ReferenceType.REPORTER);
    }

    public ReferenceResolution resolveForYear(String reporterCode, int year) {
        return resolveForYearInternal(reporterCode, year);
    }

    public ReferenceResolution resolveOnDate(String reporterCode, LocalDate date) {
        return resolveOnDateInternal(reporterCode, date);
    }

    @Override
    protected Optional<ReferenceEntry> findEntry(long snapshotId, String code) {
        return repository.findReporter(snapshotId, code);
    }

    @Override
    protected List<ReferenceEntry> findOtherEntriesByIso3(long snapshotId, String isoAlpha3, String excludingCode) {
        return repository.findOtherReportersByIso3(snapshotId, isoAlpha3, excludingCode);
    }

    @Override
    protected ReferenceResolution resolveValidEntryForYear(ReferenceRepository.SnapshotInfo snapshot,
                                                           ReferenceEntry entry, int year) {
        if (entry.isGroup()) {
            return unmappedGroup(snapshot, entry);
        }
        return resolveByIso3(snapshot, entry,
                peer -> peer.validityForYear(year) == ReferenceValidity.FULL_YEAR);
    }

    @Override
    protected ReferenceResolution resolveValidEntryOnDate(ReferenceRepository.SnapshotInfo snapshot,
                                                          ReferenceEntry entry, LocalDate date) {
        if (entry.isGroup()) {
            return unmappedGroup(snapshot, entry);
        }
        return resolveByIso3(snapshot, entry, peer -> peer.validOn(date));
    }
}

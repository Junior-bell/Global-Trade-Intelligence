package com.gtie.reference;

import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Resolves official partner references. Partner code 0 with ISO3 W00 is the
 * sole explicit World mapping; other groups and ambiguous ISO3 aliases fail closed.
 */
@Service
public class PartnerReferenceResolver extends AbstractReferenceResolver {
    public PartnerReferenceResolver(ReferenceRepository repository) {
        super(repository, ReferenceType.PARTNER);
    }

    public ReferenceResolution resolveForYear(String partnerCode, int year) {
        return resolveForYearInternal(partnerCode, year);
    }

    public ReferenceResolution resolveOnDate(String partnerCode, LocalDate date) {
        return resolveOnDateInternal(partnerCode, date);
    }

    @Override
    protected Optional<ReferenceEntry> findEntry(long snapshotId, String code) {
        return repository.findPartner(snapshotId, code);
    }

    @Override
    protected List<ReferenceEntry> findOtherEntriesByIso3(long snapshotId, String isoAlpha3, String excludingCode) {
        return repository.findOtherPartnersByIso3(snapshotId, isoAlpha3, excludingCode);
    }

    @Override
    protected ReferenceResolution resolveValidEntryForYear(ReferenceRepository.SnapshotInfo snapshot,
                                                           ReferenceEntry entry, int year) {
        ReferenceResolution world = resolveWorld(snapshot, entry);
        if (world != null) {
            return world;
        }
        if (entry.isGroup()) {
            return unmappedGroup(snapshot, entry);
        }
        return resolveByIso3(snapshot, entry,
                peer -> peer.validityForYear(year) == ReferenceValidity.FULL_YEAR);
    }

    @Override
    protected ReferenceResolution resolveValidEntryOnDate(ReferenceRepository.SnapshotInfo snapshot,
                                                          ReferenceEntry entry, LocalDate date) {
        ReferenceResolution world = resolveWorld(snapshot, entry);
        if (world != null) {
            return world;
        }
        if (entry.isGroup()) {
            return unmappedGroup(snapshot, entry);
        }
        return resolveByIso3(snapshot, entry, peer -> peer.validOn(date));
    }

    private ReferenceResolution resolveWorld(ReferenceRepository.SnapshotInfo snapshot, ReferenceEntry entry) {
        if (!"0".equals(entry.externalCode()) || !"W00".equals(entry.isoAlpha3())) {
            return null;
        }
        Optional<Long> worldId = repository.findWorldCountryId();
        if (worldId.isEmpty()) {
            return ReferenceResolution.unresolved(ReferenceType.PARTNER, entry.externalCode(), snapshot,
                    ReferenceIssues.WORLD_TARGET_MISSING, entry);
        }
        return ReferenceResolution.resolved(ReferenceType.PARTNER, entry.externalCode(), snapshot,
                worldId.get(), "WLD", entry);
    }
}

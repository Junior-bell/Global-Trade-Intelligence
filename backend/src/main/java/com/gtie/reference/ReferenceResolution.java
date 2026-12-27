package com.gtie.reference;

/**
 * Outcome of resolving an external code. A null countryId with an issueCode is
 * a deliberate fail-closed result; unresolved codes remain nullable upstream.
 */
public record ReferenceResolution(
        ReferenceType referenceType,
        String externalCode,
        Long snapshotId,
        String snapshotChecksumSha256,
        Long countryId,
        String countryIso3,
        String issueCode,
        ReferenceEntry entry
) {
    public boolean resolved() {
        return countryId != null && issueCode == null;
    }

    static ReferenceResolution resolved(ReferenceType type, String code, ReferenceRepository.SnapshotInfo snapshot,
                                        long countryId, String countryIso3, ReferenceEntry entry) {
        return new ReferenceResolution(type, code, snapshot.id(), snapshot.checksumSha256(),
                countryId, countryIso3, null, entry);
    }

    static ReferenceResolution unresolved(ReferenceType type, String code, ReferenceRepository.SnapshotInfo snapshot,
                                          String issueCode, ReferenceEntry entry) {
        return new ReferenceResolution(type, code, snapshot == null ? null : snapshot.id(),
                snapshot == null ? null : snapshot.checksumSha256(), null, null, issueCode, entry);
    }
}

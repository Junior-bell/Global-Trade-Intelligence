package com.gtie.reference;

/** Result of loading a checked reference file into an immutable snapshot. */
public record ReferenceLoadResult(
        long snapshotId,
        ReferenceType referenceType,
        String checksumSha256,
        int entryCount,
        boolean newlyLoaded
) {
}

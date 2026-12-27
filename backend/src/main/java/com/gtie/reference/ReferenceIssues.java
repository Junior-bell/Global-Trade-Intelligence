package com.gtie.reference;

/** Stable issue codes for fail-closed reference resolution. */
public final class ReferenceIssues {
    public static final String INVALID_CODE = "INVALID_REFERENCE_CODE";
    public static final String SNAPSHOT_MISSING = "REFERENCE_SNAPSHOT_MISSING";
    public static final String UNKNOWN_CODE = "REFERENCE_CODE_UNKNOWN";
    public static final String NOT_YET_EFFECTIVE = "REFERENCE_VALIDITY_NOT_YET_EFFECTIVE";
    public static final String EXPIRED = "REFERENCE_VALIDITY_EXPIRED";
    public static final String PARTIAL_YEAR = "REFERENCE_VALIDITY_PARTIAL_YEAR";
    public static final String GROUP_UNMAPPED = "REFERENCE_GROUP_UNMAPPED";
    public static final String ISO3_UNMAPPED = "REFERENCE_ISO3_UNMAPPED";
    public static final String ISO3_AMBIGUOUS = "REFERENCE_ISO3_AMBIGUOUS";
    public static final String WORLD_TARGET_MISSING = "REFERENCE_WORLD_TARGET_MISSING";

    private ReferenceIssues() {
    }
}

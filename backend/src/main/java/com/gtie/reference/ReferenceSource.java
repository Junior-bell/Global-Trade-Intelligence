package com.gtie.reference;

/** Provenance metadata supplied with an official reference snapshot file. */
public record ReferenceSource(
        String sourceName,
        String sourceUrl,
        String originalFilename,
        String contentType,
        String notes
) {
    public ReferenceSource {
        if (sourceName == null || sourceName.isBlank()) {
            throw new IllegalArgumentException("sourceName is required");
        }
        if (originalFilename == null || originalFilename.isBlank()) {
            throw new IllegalArgumentException("originalFilename is required");
        }
    }
}

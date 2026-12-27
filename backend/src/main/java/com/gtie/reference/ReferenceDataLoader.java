package com.gtie.reference;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Loads official reference JSON bytes into an immutable, checksummed snapshot. */
@Service
public class ReferenceDataLoader {
    private final ReferenceRepository repository;
    private final ReferenceJsonParser parser;
    private final TransactionTemplate tx;

    public ReferenceDataLoader(ReferenceRepository repository, ReferenceJsonParser parser,
                               PlatformTransactionManager txManager) {
        this.repository = repository;
        this.parser = parser;
        this.tx = new TransactionTemplate(txManager);
    }

    public ReferenceLoadResult loadReporters(byte[] json, ReferenceSource source) {
        return load(ReferenceType.REPORTER, json, source);
    }

    public ReferenceLoadResult loadPartners(byte[] json, ReferenceSource source) {
        return load(ReferenceType.PARTNER, json, source);
    }

    private ReferenceLoadResult load(ReferenceType type, byte[] json, ReferenceSource source) {
        if (source == null) {
            throw new IllegalArgumentException("reference source metadata is required");
        }
        List<ReferenceEntry> entries = type == ReferenceType.REPORTER
                ? parser.parseReporters(json)
                : parser.parsePartners(json);
        String checksum = sha256Hex(json);
        long sizeBytes = json.length;

        ReferenceLoadResult result = tx.execute(status -> persist(type, source, checksum, sizeBytes, entries));
        return Objects.requireNonNull(result, "Reference snapshot persistence returned no result");
    }

    private ReferenceLoadResult persist(ReferenceType type, ReferenceSource source, String checksum,
                                        long sizeBytes, List<ReferenceEntry> entries) {
        Optional<ReferenceRepository.SnapshotInfo> existing =
                repository.findSnapshotByChecksum(type, checksum);
        if (existing.isPresent()) {
            ReferenceRepository.SnapshotInfo snapshot = existing.get();
            return new ReferenceLoadResult(snapshot.id(), type, checksum, snapshot.entryCount(), false);
        }

        long snapshotId = repository.insertSnapshot(type, source, checksum, sizeBytes, entries.size());
        for (ReferenceEntry entry : entries) {
            if (type == ReferenceType.REPORTER) {
                repository.insertReporterEntry(snapshotId, entry);
            } else {
                repository.insertPartnerEntry(snapshotId, entry);
            }
        }
        return new ReferenceLoadResult(snapshotId, type, checksum, entries.size(), true);
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}

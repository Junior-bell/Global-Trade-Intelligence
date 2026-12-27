package com.gtie.ingestion;

import com.gtie.ingestion.CsvTradeParser.ParsedRow;
import com.gtie.ingestion.IngestionRepository.HsVersionRow;
import com.gtie.ingestion.TradeCsvValidator.CommodityRef;
import com.gtie.ingestion.TradeCsvValidator.CountryRef;
import com.gtie.ingestion.TradeCsvValidator.Issue;
import com.gtie.ingestion.TradeCsvValidator.Result;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** Coordinates CSV parsing, validation, raw audit persistence and core-record insertion. */
@Service
public class IngestionService {
    public static final String BATCH_RUNNING = "RUNNING";
    public static final String BATCH_COMPLETED = "COMPLETED";
    public static final String BATCH_FAILED = "FAILED";
    private static final String ROW_INSERTED = "INSERTED";
    private static final String ROW_INVALID = "INVALID";
    private static final String ROW_DUPLICATE = "DUPLICATE";
    private static final int RAW_STAGE_CHUNK_SIZE = 100;

    private final CsvTradeParser parser;
    private final TradeCsvValidator validator = new TradeCsvValidator();
    private final IngestionRepository repository;
    private final IngestionBatchStore store;
    private final TransactionTemplate tx;

    public IngestionService(CsvTradeParser parser, IngestionRepository repository,
                            JdbcClient jdbc, PlatformTransactionManager txManager) {
        this.parser = parser;
        this.repository = repository;
        this.store = new IngestionBatchStore(jdbc);
        this.tx = new TransactionTemplate(txManager);
    }

    public record ImportMetadata(String sourceName, String sourceUrl, String hsVersion,
                                 String originalFilename, String contentType, String storagePath, String notes) {}

    /** validRows = insertedRows + duplicateRows; invalidRows are rows with ERROR issues. */
    public record ImportResult(long batchId, String status, int totalRows, int validRows,
                               int invalidRows, int insertedRows, int duplicateRows, String errorMessage) {
        public boolean completed() { return BATCH_COMPLETED.equals(status); }
    }

    public static class DuplicateImportException extends RuntimeException {
        private final long existingBatchId;

        public DuplicateImportException(long existingBatchId) {
            super("An import batch with the same SHA-256 already exists: " + existingBatchId);
            this.existingBatchId = existingBatchId;
        }

        public long existingBatchId() { return existingBatchId; }
    }

    private enum RowOutcome { INSERTED, INVALID, DUPLICATE }

    private record StagedBatch(long batchId, List<Long> rawRecordIds) {}
    private record CreatedBatch(long batchId, long sourceFileId) {}

    public ImportResult ingest(InputStream csv, ImportMetadata metadata) throws IOException {
        if (csv == null) throw new IllegalArgumentException("csv stream is required");
        validateMetadata(metadata);
        byte[] bytes = csv.readAllBytes();
        long sizeBytes = bytes.length;
        String sha256 = sha256Hex(bytes);

        List<HsVersionRow> versions = repository.hsVersions();
        if (versions.stream().noneMatch(v -> v.code().equals(metadata.hsVersion()))) {
            throw new IllegalArgumentException("Unknown HS version: " + metadata.hsVersion());
        }
        Optional<Long> existing = store.findBatchIdByChecksum(sha256);
        if (existing.isPresent()) throw new DuplicateImportException(existing.orElseThrow());

        Map<String, CountryRef> countries = repository.countryLookup();
        Map<String, CommodityRef> commodities = repository.commodityLookup();
        Map<String, Long> hsCodes = repository.hsCodeLookup();
        String hsVersion = metadata.hsVersion();

        List<ParsedRow> rows;
        try {
            rows = parser.parse(new ByteArrayInputStream(bytes));
        } catch (IOException | RuntimeException parseError) {
            return recordParseFailure(metadata, sha256, sizeBytes, parseError);
        }

        CreatedBatch created;
        try {
            created = Objects.requireNonNull(tx.execute(status -> createBatch(metadata, sha256, sizeBytes, rows)),
                    "Batch creation returned no result");
        } catch (DuplicateKeyException e) {
            long existingId = store.findBatchIdByChecksum(sha256).orElseThrow(() -> e);
            throw new DuplicateImportException(existingId);
        }

        List<Long> rawRecordIds = new ArrayList<>(rows.size());
        try {
            for (int from = 0; from < rows.size(); from += RAW_STAGE_CHUNK_SIZE) {
                int start = from;
                int end = Math.min(rows.size(), start + RAW_STAGE_CHUNK_SIZE);
                List<Long> chunk = tx.execute(status ->
                        stageRawChunk(created.batchId(), created.sourceFileId(), rows.subList(start, end)));
                rawRecordIds.addAll(Objects.requireNonNull(chunk, "Raw staging returned no result"));
            }
        } catch (RuntimeException failure) {
            return compensateAndFail(created.batchId(), rows.size(), 0, 0,
                    "Batch staging failed: " + errorMessage(failure), failure);
        }
        StagedBatch staged = new StagedBatch(created.batchId(), rawRecordIds);

        Set<String> seenInBatch = new HashSet<>();
        int inserted = 0, invalid = 0, duplicate = 0, currentIndex = -1;
        try {
            for (int i = 0; i < rows.size(); i++) {
                currentIndex = i;
                ParsedRow row = rows.get(i);
                long rawRecordId = staged.rawRecordIds().get(i);
                RowOutcome outcome = tx.execute(status -> processRow(
                        staged.batchId(), rawRecordId, row, countries, commodities, hsCodes,
                        hsVersion, seenInBatch));
                if (outcome == RowOutcome.INSERTED) inserted++;
                else if (outcome == RowOutcome.DUPLICATE) duplicate++;
                else if (outcome == RowOutcome.INVALID) invalid++;
            }
            final int doneInserted = inserted, doneInvalid = invalid, doneDuplicate = duplicate;
            tx.executeWithoutResult(status -> store.completeBatch(
                    staged.batchId(), rows.size(), doneInserted, doneInvalid, doneDuplicate));
        } catch (RuntimeException failure) {
            String prefix = currentIndex >= 0
                    ? "Row " + rows.get(currentIndex).rowNumber() + " failed: "
                    : "Batch processing failed: ";
            return compensateAndFail(staged.batchId(), rows.size(), invalid, duplicate,
                    prefix + errorMessage(failure), failure);
        }
        return new ImportResult(staged.batchId(), BATCH_COMPLETED, rows.size(),
                inserted + duplicate, invalid, inserted, duplicate, null);
    }

    private CreatedBatch createBatch(ImportMetadata metadata, String sha256, long sizeBytes, List<ParsedRow> rows) {
        long batchId = store.insertBatch(metadata, sha256, rows.size(), BATCH_RUNNING, null, null);
        long sourceFileId = store.insertSourceFile(batchId, metadata, sha256, sizeBytes);
        return new CreatedBatch(batchId, sourceFileId);
    }

    private List<Long> stageRawChunk(long batchId, long sourceFileId, List<ParsedRow> rows) {
        List<Long> rawRecordIds = new ArrayList<>(rows.size());
        for (ParsedRow row : rows) rawRecordIds.add(store.insertRawRecord(batchId, sourceFileId, row));
        return rawRecordIds;
    }

    private RowOutcome processRow(long batchId, long rawRecordId, ParsedRow parsed,
                                  Map<String, CountryRef> countries, Map<String, CommodityRef> commodities,
                                  Map<String, Long> hsCodes, String hsVersion, Set<String> seenInBatch) {
        Result result = validator.validate(parsed, countries, commodities, hsCodes, hsVersion,
                seenInBatch, repository::existsInCore);
        if (result.valid()) {
            Optional<Long> saved = repository.persistTradeRecord(batchId, rawRecordId, result.row());
            if (saved.isPresent()) {
                store.updateRawOutcome(batchId, rawRecordId, ROW_INSERTED, null);
                return RowOutcome.INSERTED;
            }
            Issue conflict = new Issue("record", "DUPLICATE_EXISTING",
                    "An active record with this natural key already exists in core", "WARNING");
            store.insertIssue(batchId, rawRecordId, parsed.rowNumber(), conflict);
            store.updateRawOutcome(batchId, rawRecordId, ROW_DUPLICATE, conflict.code());
            return RowOutcome.DUPLICATE;
        }
        List<Issue> issues = result.issues();
        for (Issue issue : issues) store.insertIssue(batchId, rawRecordId, parsed.rowNumber(), issue);
        if (result.duplicate()) {
            store.updateRawOutcome(batchId, rawRecordId, ROW_DUPLICATE, issueSummary(issues));
            return RowOutcome.DUPLICATE;
        }
        store.updateRawOutcome(batchId, rawRecordId, ROW_INVALID, issueSummary(issues));
        return RowOutcome.INVALID;
    }

    private ImportResult recordParseFailure(ImportMetadata metadata, String sha256, long sizeBytes, Exception error) {
        String message = "CSV parse failed: " + errorMessage(error);
        long batchId;
        try {
            batchId = Objects.requireNonNull(tx.execute(status -> {
                long id = store.insertBatch(metadata, sha256, 0, BATCH_FAILED, message, OffsetDateTime.now());
                store.insertSourceFile(id, metadata, sha256, sizeBytes);
                return id;
            }), "Failed-batch recording returned no id");
        } catch (DuplicateKeyException e) {
            long existingId = store.findBatchIdByChecksum(sha256).orElseThrow(() -> e);
            throw new DuplicateImportException(existingId);
        }
        return new ImportResult(batchId, BATCH_FAILED, 0, 0, 0, 0, 0, message);
    }

    private ImportResult compensateAndFail(long batchId, int totalRows, int invalid, int duplicate,
                                           String message, RuntimeException failure) {
        try {
            tx.executeWithoutResult(status -> store.compensateFailedBatch(batchId, invalid, duplicate, message));
        } catch (RuntimeException cleanupFailure) {
            cleanupFailure.addSuppressed(failure);
            throw cleanupFailure;
        }
        return new ImportResult(batchId, BATCH_FAILED, totalRows, duplicate, invalid, 0, duplicate, message);
    }

    private static String issueSummary(List<Issue> issues) {
        return issues.stream().map(Issue::code).distinct().collect(Collectors.joining(", "));
    }

    private static void validateMetadata(ImportMetadata metadata) {
        if (metadata == null) throw new IllegalArgumentException("import metadata is required");
        requireText(metadata.sourceName(), "sourceName");
        requireText(metadata.hsVersion(), "hsVersion");
        requireText(metadata.originalFilename(), "originalFilename");
        requireText(metadata.storagePath(), "storagePath");
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(field + " is required");
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private static String errorMessage(Throwable error) {
        String message = error.getMessage();
        return message == null || message.isBlank() ? error.getClass().getSimpleName() : message;
    }
}

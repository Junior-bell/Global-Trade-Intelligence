package com.gtie.ingestion;

/** Structured HTTP response for an ingestion request; mirrors IngestionService.ImportResult. */
public record IngestionImportResponse(long batchId, String status, Statistics statistics, String errorMessage) {
    public record Statistics(int totalRows, int validRows, int invalidRows, int insertedRows, int duplicateRows) {}

    public static IngestionImportResponse from(IngestionService.ImportResult result) {
        return new IngestionImportResponse(
                result.batchId(),
                result.status(),
                new Statistics(result.totalRows(), result.validRows(), result.invalidRows(),
                        result.insertedRows(), result.duplicateRows()),
                result.errorMessage());
    }
}

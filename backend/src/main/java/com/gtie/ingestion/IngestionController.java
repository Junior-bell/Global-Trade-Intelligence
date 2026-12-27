package com.gtie.ingestion;

import com.gtie.common.ApiException;
import org.springframework.boot.autoconfigure.web.servlet.MultipartProperties;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.unit.DataSize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.Locale;
import java.util.Set;

/** HTTP boundary for CSV ingestion; request validation only, processing is delegated to IngestionService. */
@RestController
@RequestMapping("/api/v1/ingestion")
public class IngestionController {
    private static final Set<String> CSV_CONTENT_TYPES = Set.of("text/csv", "application/csv");

    private final IngestionService ingestionService;
    private final DataSize maxFileSize;

    public IngestionController(IngestionService ingestionService, MultipartProperties multipartProperties) {
        this.ingestionService = ingestionService;
        this.maxFileSize = multipartProperties.getMaxFileSize();
    }

    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<IngestionImportResponse> importCsv(
            @RequestPart(name = "file", required = false) MultipartFile file,
            @RequestParam(name = "sourceName", required = false) String sourceName,
            @RequestParam(name = "sourceUrl", required = false) String sourceUrl,
            @RequestParam(name = "hsVersion", required = false) String hsVersion,
            @RequestParam(name = "storagePath", required = false) String storagePath,
            @RequestParam(name = "notes", required = false) String notes) {
        String contentType = validateFile(file);
        String originalFilename = originalFilename(file);
        IngestionService.ImportMetadata metadata = new IngestionService.ImportMetadata(
                requiredText(sourceName, "sourceName"),
                optionalSourceUrl(sourceUrl),
                requiredText(hsVersion, "hsVersion"),
                originalFilename,
                contentType,
                requiredText(storagePath, "storagePath"),
                optionalText(notes));

        IngestionService.ImportResult result;
        try (InputStream input = file.getInputStream()) {
            result = ingestionService.ingest(input, metadata);
        } catch (IngestionService.DuplicateImportException e) {
            throw new ApiException(HttpStatus.CONFLICT, e.getMessage());
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "Unable to read uploaded CSV: " + e.getMessage());
        }

        HttpStatus status = result.completed() ? HttpStatus.CREATED : HttpStatus.UNPROCESSABLE_ENTITY;
        return ResponseEntity.status(status).body(IngestionImportResponse.from(result));
    }

    private String validateFile(MultipartFile file) {
        if (file == null) throw new IllegalArgumentException("file is required");
        if (file.isEmpty()) throw new IllegalArgumentException("file must not be empty");
        if (file.getSize() > maxFileSize.toBytes()) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE,
                    "File exceeds the " + formatSize(maxFileSize) + " upload limit");
        }
        String rawContentType = file.getContentType();
        String normalized = rawContentType == null ? ""
                : rawContentType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        if (!CSV_CONTENT_TYPES.contains(normalized)) {
            String actual = rawContentType == null || rawContentType.isBlank() ? "(missing)" : rawContentType;
            throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    "Unsupported CSV content type: " + actual + ". Expected text/csv or application/csv");
        }
        return normalized;
    }

    private static String originalFilename(MultipartFile file) {
        String raw = file.getOriginalFilename();
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("file original filename is required");
        }
        String normalized = raw.replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        String name = (slash >= 0 ? normalized.substring(slash + 1) : normalized).trim();
        if (name.isBlank()) throw new IllegalArgumentException("file original filename is required");
        return name;
    }

    private static String requiredText(String value, String field) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(field + " is required");
        return value.trim();
    }

    private static String optionalText(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String optionalSourceUrl(String value) {
        String url = optionalText(value);
        if (url == null) return null;
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("sourceUrl must be an absolute http(s) URL");
        }
        String scheme = uri.getScheme();
        boolean http = "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
        if (!http || uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalArgumentException("sourceUrl must be an absolute http(s) URL");
        }
        return url;
    }

    private static String formatSize(DataSize size) {
        long bytes = size.toBytes();
        if (bytes > 0 && bytes % (1024L * 1024L) == 0) return (bytes / (1024L * 1024L)) + " MB";
        if (bytes > 0 && bytes % 1024L == 0) return (bytes / 1024L) + " KB";
        return bytes + " bytes";
    }
}

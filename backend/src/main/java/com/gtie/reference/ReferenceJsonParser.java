package com.gtie.reference;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Parses the two official UN Comtrade reference JSON layouts. The parsers are
 * intentionally separate because reporters use reporterCode/reporterDesc while
 * partners use PartnerCode/PartnerDesc.
 */
@Component
public class ReferenceJsonParser {
    private record FieldSet(String code, String description, String note, String iso2, String iso3) {}

    private static final FieldSet REPORTER_FIELDS = new FieldSet(
            "reporterCode", "reporterDesc", "reporterNote",
            "reporterCodeIsoAlpha2", "reporterCodeIsoAlpha3");
    private static final FieldSet PARTNER_FIELDS = new FieldSet(
            "PartnerCode", "PartnerDesc", "partnerNote",
            "PartnerCodeIsoAlpha2", "PartnerCodeIsoAlpha3");

    private final ObjectMapper objectMapper;

    public ReferenceJsonParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public List<ReferenceEntry> parseReporters(byte[] json) {
        return parse(json, REPORTER_FIELDS);
    }

    public List<ReferenceEntry> parsePartners(byte[] json) {
        return parse(json, PARTNER_FIELDS);
    }

    private List<ReferenceEntry> parse(byte[] json, FieldSet fields) {
        if (json == null) {
            throw new IllegalArgumentException("reference JSON is required");
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(json);
        } catch (IOException e) {
            throw new IllegalArgumentException("Invalid reference JSON: " + e.getMessage(), e);
        }
        if (root == null || !root.isObject()) {
            throw new IllegalArgumentException("Reference JSON root must be an object");
        }
        JsonNode results = root.get("results");
        if (results == null || !results.isArray()) {
            throw new IllegalArgumentException("Reference JSON must contain a results array");
        }

        List<ReferenceEntry> entries = new ArrayList<>(results.size());
        Set<String> codes = new HashSet<>();
        Set<Integer> sourceIds = new HashSet<>();
        for (int index = 0; index < results.size(); index++) {
            JsonNode node = results.get(index);
            if (node == null || !node.isObject()) {
                throw new IllegalArgumentException("Reference entry " + index + " must be an object");
            }
            try {
                ReferenceEntry entry = parseEntry(node, fields);
                if (!codes.add(entry.externalCode())) {
                    throw new IllegalArgumentException("duplicate external code " + entry.externalCode());
                }
                if (!sourceIds.add(entry.sourceEntryId())) {
                    throw new IllegalArgumentException("duplicate source id " + entry.sourceEntryId());
                }
                entries.add(entry);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Invalid reference entry at index " + index + ": " + e.getMessage(), e);
            }
        }
        return List.copyOf(entries);
    }

    private ReferenceEntry parseEntry(JsonNode node, FieldSet fields) {
        int sourceEntryId = requiredInt(node, "id");
        String externalCode = requiredCode(node, fields.code());
        String officialText = requiredText(node, "text");
        String officialDescription = requiredText(node, fields.description());
        String officialNote = optionalText(node, fields.note());
        String isoAlpha2 = optionalText(node, fields.iso2());
        String isoAlpha3 = requiredText(node, fields.iso3());
        LocalDate effectiveDate = parseDate(requiredText(node, "entryEffectiveDate"), "entryEffectiveDate");
        LocalDate expiryDate = optionalDate(node, "entryExpiredDate");
        boolean isGroup = requiredBoolean(node, "isGroup");
        return new ReferenceEntry(sourceEntryId, externalCode, officialText, officialDescription,
                officialNote, isoAlpha2, isoAlpha3, effectiveDate, expiryDate, isGroup);
    }

    private static int requiredInt(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || !value.isIntegralNumber() || !value.canConvertToInt()) {
            throw new IllegalArgumentException(field + " must be an integer");
        }
        return value.intValue();
    }

    private static String requiredCode(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || !value.isIntegralNumber()) {
            throw new IllegalArgumentException(field + " must be an integer external code");
        }
        return value.bigIntegerValue().toString();
    }

    private static String requiredText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || !value.isTextual()) {
            throw new IllegalArgumentException(field + " must be a string");
        }
        return value.textValue();
    }

    private static String optionalText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw new IllegalArgumentException(field + " must be a string or null");
        }
        return value.textValue();
    }

    private static boolean requiredBoolean(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || !value.isBoolean()) {
            throw new IllegalArgumentException(field + " must be a boolean");
        }
        return value.booleanValue();
    }

    private static LocalDate optionalDate(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw new IllegalArgumentException(field + " must be a date string or null");
        }
        return parseDate(value.textValue(), field);
    }

    private static LocalDate parseDate(String value, String field) {
        try {
            if (value.length() == 10) {
                return LocalDate.parse(value);
            }
            return LocalDateTime.parse(value).toLocalDate();
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(field + " must be an ISO date or local date-time: " + value, e);
        }
    }
}

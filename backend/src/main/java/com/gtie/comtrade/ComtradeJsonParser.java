package com.gtie.comtrade;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.StreamReadFeature;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Strict parser for the UN Comtrade preview JSON response structure.
 *
 * <p>Rows stay in source order and retain their exact original JSON object in
 * {@link ComtradeSourceRow#rawJson()}. This component performs structural
 * validation only (envelope shape, field presence, JSON primitive types and
 * exact numeric parsing). It never decides whether a row belongs in GTIE's
 * analytical dataset and never filters aggregate or reported rows.
 */
@Component
public class ComtradeJsonParser {
    private final JsonFactory jsonFactory;

    public ComtradeJsonParser() {
        this.jsonFactory = JsonFactory.builder()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .build();
    }

    public ComtradePreviewResponse parse(byte[] json) {
        String sourceText = decodeUtf8(json);
        try (JsonParser parser = jsonFactory.createParser(sourceText)) {
            return parseResponse(parser, sourceText);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid Comtrade JSON: " + e.getOriginalMessage(), e);
        } catch (IOException e) {
            throw new IllegalArgumentException("Unable to read Comtrade JSON: " + e.getMessage(), e);
        }
    }

    private ComtradePreviewResponse parseResponse(JsonParser parser, String sourceText) throws IOException {
        JsonToken first = parser.nextToken();
        if (first != JsonToken.START_OBJECT) {
            throw invalid("root", "expected JSON object, found " + describe(first));
        }

        String elapsedTime = null;
        Integer count = null;
        List<ComtradeSourceRow> data = null;
        String error = null;
        boolean elapsedTimeSeen = false;
        boolean countSeen = false;
        boolean dataSeen = false;
        boolean errorSeen = false;
        boolean detailsSeen = false;

        while (true) {
            JsonToken token = parser.nextToken();
            if (token == JsonToken.END_OBJECT) {
                break;
            }
            if (token == null) {
                throw invalid("root", "unexpected end of JSON object");
            }
            if (token != JsonToken.FIELD_NAME) {
                throw invalid("root", "expected a field name");
            }
            String field = parser.currentName();
            JsonToken valueToken = parser.nextToken();
            if (valueToken == null) {
                throw invalid("root." + field, "missing value");
            }
            switch (field) {
                case "elapsedTime" -> {
                    if (elapsedTimeSeen) {
                        throw invalid("root.elapsedTime", "duplicate field");
                    }
                    elapsedTimeSeen = true;
                    elapsedTime = nullableString(parser, valueToken, "root.elapsedTime");
                }
                case "count" -> {
                    if (countSeen) {
                        throw invalid("root.count", "duplicate field");
                    }
                    countSeen = true;
                    count = nonNegativeInt(parser, valueToken, "root.count");
                }
                case "data" -> {
                    if (dataSeen) {
                        throw invalid("root.data", "duplicate field");
                    }
                    dataSeen = true;
                    if (valueToken != JsonToken.START_ARRAY) {
                        throw invalid("root.data", "expected array, found " + describe(valueToken));
                    }
                    data = parseData(parser, sourceText);
                }
                case "error" -> {
                    if (errorSeen) {
                        throw invalid("root.error", "duplicate field");
                    }
                    errorSeen = true;
                    error = nullableString(parser, valueToken, "root.error");
                }
                case "details" -> {
                    if (detailsSeen) {
                        throw invalid("root.details", "duplicate field");
                    }
                    detailsSeen = true;
                    if (valueToken == JsonToken.START_OBJECT || valueToken == JsonToken.START_ARRAY) {
                        parser.skipChildren();
                    }
                }
                default -> throw invalid("root", "unknown field '" + field + "'");
            }
        }

        JsonToken trailing = parser.nextToken();
        if (trailing != null) {
            throw invalid("root", "unexpected trailing JSON content");
        }
        if (error != null && !error.isBlank()) {
            throw new IllegalArgumentException("Comtrade error response: " + error);
        }

        List<String> missing = new ArrayList<>();
        if (!elapsedTimeSeen) {
            missing.add("elapsedTime");
        }
        if (!countSeen) {
            missing.add("count");
        }
        if (!dataSeen) {
            missing.add("data");
        }
        if (!errorSeen) {
            missing.add("error");
        }
        if (!missing.isEmpty()) {
            throw invalid("root", "missing required field(s): " + String.join(", ", missing));
        }
        if (detailsSeen) {
            throw invalid("root", "unexpected field 'details'");
        }
        if (count != data.size()) {
            throw invalid("root.count", "count " + count + " does not match data length " + data.size());
        }
        return new ComtradePreviewResponse(elapsedTime, count, data, error);
    }

    private List<ComtradeSourceRow> parseData(JsonParser parser, String sourceText) throws IOException {
        List<ComtradeSourceRow> rows = new ArrayList<>();
        while (true) {
            JsonToken token = parser.nextToken();
            if (token == JsonToken.END_ARRAY) {
                break;
            }
            if (token == null) {
                throw invalid("root.data", "unexpected end of JSON array");
            }
            int index = rows.size();
            if (token != JsonToken.START_OBJECT) {
                throw invalid("data[" + index + "]", "expected JSON object, found " + describe(token));
            }
            try {
                rows.add(ComtradeRowParser.parseRow(parser, sourceText, index));
            } catch (JsonProcessingException e) {
                throw new IllegalArgumentException(
                        "Invalid Comtrade JSON at data[" + index + "]: " + e.getOriginalMessage(), e);
            }
        }
        return rows;
    }

    private static int nonNegativeInt(JsonParser parser, JsonToken token, String path) throws IOException {
        if (token != JsonToken.VALUE_NUMBER_INT) {
            throw invalid(path, "expected non-negative integer, found " + describe(token));
        }
        BigInteger value = parser.getBigIntegerValue();
        if (value.signum() < 0 || value.compareTo(BigInteger.valueOf(Integer.MAX_VALUE)) > 0) {
            throw invalid(path, "expected non-negative integer within 32-bit range");
        }
        return value.intValue();
    }

    private static String nullableString(JsonParser parser, JsonToken token, String path) throws IOException {
        if (token == JsonToken.VALUE_NULL) {
            return null;
        }
        if (token == JsonToken.VALUE_STRING) {
            return parser.getText();
        }
        throw invalid(path, "expected string or null, found " + describe(token));
    }

    private static String decodeUtf8(byte[] json) {
        if (json == null) {
            throw new IllegalArgumentException("Comtrade JSON is required");
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(json))
                    .toString();
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("Invalid UTF-8 in Comtrade JSON", e);
        }
    }

    private static String describe(JsonToken token) {
        if (token == null) {
            return "end of input";
        }
        return switch (token) {
            case VALUE_NULL -> "null";
            case VALUE_STRING -> "string";
            case VALUE_NUMBER_INT -> "integer";
            case VALUE_NUMBER_FLOAT -> "decimal";
            case VALUE_TRUE, VALUE_FALSE -> "boolean";
            case START_OBJECT -> "object";
            case START_ARRAY -> "array";
            default -> token.name().toLowerCase();
        };
    }

    private static IllegalArgumentException invalid(String path, String message) {
        return new IllegalArgumentException("Invalid Comtrade JSON at " + path + ": " + message);
    }
}

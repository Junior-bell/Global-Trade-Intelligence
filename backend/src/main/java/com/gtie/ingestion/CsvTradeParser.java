package com.gtie.ingestion;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Parses GTIE canonical CSV and common UN Comtrade CSV headers. No validation policy here. */
@Component
public class CsvTradeParser {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Map<String, List<String>> ALIASES = Map.of(
            "reporter", List.of("reporter", "reporter_code", "reportercode", "reporteriso", "reporter_iso"),
            "partner", List.of("partner", "partner_code", "partnercode", "partneriso", "partner_iso"),
            "year", List.of("year", "refyear", "ref_year", "period"),
            "flow", List.of("flow", "flowcode", "flow_code"),
            "hsCode", List.of("hs_code", "hscode", "hs", "cmdcode", "cmd_code", "chapter"),
            "tradeValue", List.of("trade_value_usd", "trade_value", "primaryvalue", "tradevalue", "value"),
            "netWeight", List.of("net_weight", "netweight", "netwt", "netwgt", "net_weight_kg"),
            "quantity", List.of("quantity", "qty")
    );
    private static final Set<String> REQUIRED_COLUMNS = Set.of(
            "reporter", "partner", "year", "flow", "hsCode", "tradeValue");
    public record ParsedRow(int rowNumber, String reporter, String partner, String year, String flow,
                            String hsCode, String tradeValue, String netWeight, String quantity, String rawJson) {}

    private static String norm(String s) {
        return s == null ? "" : s.replace("\uFEFF", "").trim().toLowerCase(Locale.ROOT).replace(" ", "_");
    }

    public List<ParsedRow> parse(InputStream input) throws IOException {
        BufferedReader br = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8));
        br.mark(1);
        if (br.read() != 0xFEFF) br.reset();
        CSVFormat format = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true)
                .setIgnoreEmptyLines(true).setTrim(true).setIgnoreSurroundingSpaces(true).build();
        try (CSVParser parser = format.parse(br)) {
            Map<String, Integer> header = new HashMap<>();
            List<String> originalHeaders = new ArrayList<>();
            for (Map.Entry<String, Integer> e : parser.getHeaderMap().entrySet()) {
                header.put(norm(e.getKey()), e.getValue());
                while (originalHeaders.size() <= e.getValue()) originalHeaders.add(null);
                originalHeaders.set(e.getValue(), e.getKey().replace("\uFEFF", "").trim());
            }
            Map<String, Integer> idx = new HashMap<>();
            List<String> missing = new ArrayList<>();
            for (Map.Entry<String, List<String>> e : ALIASES.entrySet()) {
                Integer found = null;
                for (String alias : e.getValue()) if (header.containsKey(norm(alias))) { found = header.get(norm(alias)); break; }
                if (found == null) {
                    if (REQUIRED_COLUMNS.contains(e.getKey())) missing.add(e.getKey());
                } else idx.put(e.getKey(), found);
            }
            if (!missing.isEmpty()) throw new IllegalArgumentException("Missing required column(s): " + String.join(", ", missing));
            List<ParsedRow> rows = new ArrayList<>();
            for (CSVRecord rec : parser) {
                Map<String, String> raw = new LinkedHashMap<>();
                for (int i = 0; i < originalHeaders.size(); i++) raw.put(originalHeaders.get(i), i < rec.size() ? rec.get(i) : "");
                rows.add(new ParsedRow((int) rec.getRecordNumber(), get(rec, idx.get("reporter")), get(rec, idx.get("partner")),
                        get(rec, idx.get("year")), get(rec, idx.get("flow")), get(rec, idx.get("hsCode")),
                        get(rec, idx.get("tradeValue")), get(rec, idx.get("netWeight")), get(rec, idx.get("quantity")),
                        JSON.writeValueAsString(raw)));
            }
            return rows;
        }
    }

    private static String get(CSVRecord rec, Integer i) {
        return i == null || i >= rec.size() || rec.get(i) == null ? "" : rec.get(i).trim();
    }
}

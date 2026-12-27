package com.gtie.ingestion;

import com.gtie.ingestion.TradeCsvValidator.CommodityRef;
import com.gtie.ingestion.TradeCsvValidator.CountryRef;
import com.gtie.ingestion.TradeCsvValidator.Result;
import com.gtie.ingestion.TradeCsvValidator.ValidRow;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/** In-memory lookup fixtures for pure TradeCsvValidator tests. */
final class ValidatorFixtures {
    static final long IND = 1L;
    static final long DEU = 2L;
    static final long WLD = 3L;
    static final long CHN = 4L;
    static final long COMM_85 = 10L;
    static final long COMM_84 = 11L;
    static final long HS_85 = 100L;
    static final long HS_84 = 101L;
    static final String HS_VERSION = "HS2022";

    final TradeCsvValidator validator = new TradeCsvValidator();
    final Map<String, CountryRef> countries = new HashMap<>();
    final Map<String, CommodityRef> commodities = new HashMap<>();
    final Map<String, Long> hsCodes = new HashMap<>();
    final Set<String> seenInBatch = new HashSet<>();

    ValidatorFixtures() {
        // ISO3 tokens only: numeric Comtrade-to-seed crosswalk is intentionally not part of the validator.
        countries.put("IND", new CountryRef(IND, "IND", false));
        countries.put("DEU", new CountryRef(DEU, "DEU", false));
        countries.put("CHN", new CountryRef(CHN, "CHN", false));
        countries.put("WLD", new CountryRef(WLD, "WLD", true));
        commodities.put("85", new CommodityRef(COMM_85, "85"));
        commodities.put("84", new CommodityRef(COMM_84, "84"));
        hsCodes.put(HS_VERSION + "|85", HS_85);
        hsCodes.put(HS_VERSION + "|84", HS_84);
    }

    CsvTradeParser.ParsedRow row(String reporter, String partner, String year, String flow,
                                 String hsCode, String tradeValue, String netWeight, String quantity) {
        return new CsvTradeParser.ParsedRow(1, reporter, partner, year, flow, hsCode,
                tradeValue, netWeight, quantity, "{}");
    }

    CsvTradeParser.ParsedRow row(String reporter, String partner, String year, String flow,
                                 String hsCode, String tradeValue) {
        return row(reporter, partner, year, flow, hsCode, tradeValue, "", "");
    }

    Result validate(CsvTradeParser.ParsedRow row, Predicate<ValidRow> existsInCore) {
        return validator.validate(row, countries, commodities, hsCodes, HS_VERSION, seenInBatch, existsInCore);
    }

    Result validate(CsvTradeParser.ParsedRow row) {
        return validate(row, r -> false);
    }
}

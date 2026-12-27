package com.gtie.ingestion;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CsvTradeParserTest {
    private final CsvTradeParser parser = new CsvTradeParser();

    private List<CsvTradeParser.ParsedRow> parse(String csv) throws IOException {
        return parser.parse(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void parsesMandatorySixColumnCsvWithoutOptionalColumns() throws IOException {
        List<CsvTradeParser.ParsedRow> rows = parse("""
                reporter_code,partner_code,year,flow,hs_code,trade_value_usd
                IND,DEU,2025,EXPORT,85,123456789.50
                """);

        assertEquals(1, rows.size());
        CsvTradeParser.ParsedRow row = rows.get(0);
        assertEquals(1, row.rowNumber());
        assertEquals("IND", row.reporter());
        assertEquals("DEU", row.partner());
        assertEquals("2025", row.year());
        assertEquals("EXPORT", row.flow());
        assertEquals("85", row.hsCode());
        assertEquals("123456789.50", row.tradeValue());
        assertEquals("", row.netWeight());
        assertEquals("", row.quantity());
        assertTrue(row.rawJson().contains("\"trade_value_usd\":\"123456789.50\""));
    }

    @Test
    void parsesActualComtradeHeadersWithoutOptionalColumns() throws IOException {
        List<CsvTradeParser.ParsedRow> rows = parse("""
                reporterCode,partnerCode,refYear,flowCode,cmdCode,primaryValue
                699,276,2023,M,85,1597576691.07
                """);

        assertEquals(1, rows.size());
        CsvTradeParser.ParsedRow row = rows.get(0);
        assertEquals("699", row.reporter());
        assertEquals("276", row.partner());
        assertEquals("2023", row.year());
        assertEquals("M", row.flow());
        assertEquals("85", row.hsCode());
        assertEquals("1597576691.07", row.tradeValue());
        assertEquals("", row.netWeight());
        assertEquals("", row.quantity());
    }

    @Test
    void parsesActualComtradeHeadersIncludingNetWgtAndQty() throws IOException {
        List<CsvTradeParser.ParsedRow> rows = parse("""
                classificationCode,refYear,period,reporterCode,reporterISO,reporterDesc,flowCode,flowDesc,partnerCode,partnerISO,partnerDesc,cmdCode,cmdDesc,primaryValue,netWgt,qty,qtyUnitCode
                H6,2023,2023,699,,India,M,Imports,276,,Germany,85,,1597576691.07,1234.5,50,-1
                """);

        assertEquals(1, rows.size());
        CsvTradeParser.ParsedRow row = rows.get(0);
        assertEquals("699", row.reporter());
        assertEquals("276", row.partner());
        assertEquals("2023", row.year());
        assertEquals("M", row.flow());
        assertEquals("85", row.hsCode());
        assertEquals("1597576691.07", row.tradeValue());
        assertEquals("1234.5", row.netWeight());
        assertEquals("50", row.quantity());
        assertTrue(row.rawJson().contains("\"netWgt\":\"1234.5\""));
        assertTrue(row.rawJson().contains("\"qty\":\"50\""));
    }

    @Test
    void handlesUtf8BomAndWhitespace() throws IOException {
        String csv = "\uFEFF ReporterCode , PartnerCode , RefYear , FlowCode , CmdCode , PrimaryValue \r\n"
                + " 699 , 276 , 2023 , X , 85 , 1234.50 \r\n\r\n";

        List<CsvTradeParser.ParsedRow> rows = parse(csv);

        assertEquals(1, rows.size());
        CsvTradeParser.ParsedRow row = rows.get(0);
        assertEquals("699", row.reporter());
        assertEquals("276", row.partner());
        assertEquals("2023", row.year());
        assertEquals("X", row.flow());
        assertEquals("85", row.hsCode());
        assertEquals("1234.50", row.tradeValue());
        assertEquals("", row.netWeight());
        assertEquals("", row.quantity());
        assertFalse(row.rawJson().contains("\uFEFF"));
        assertTrue(row.rawJson().contains("\"ReporterCode\":\"699\""));
    }

    @Test
    void rejectsCsvMissingARequiredColumnAndNamesOnlyThatColumn() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> parse("""
                reporter_code,partner_code,year,flow,hs_code
                IND,DEU,2025,EXPORT,85
                """));

        assertTrue(error.getMessage().contains("tradeValue"));
        assertFalse(error.getMessage().contains("netWeight"));
        assertFalse(error.getMessage().contains("quantity"));
    }
}

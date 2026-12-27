package com.gtie.ingestion;

import com.gtie.ingestion.TradeCsvValidator.Issue;
import com.gtie.ingestion.TradeCsvValidator.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class TradeCsvValidatorNumericTest {
    private ValidatorFixtures f;

    @BeforeEach
    void setUp() {
        f = new ValidatorFixtures();
    }

    @Test
    void acceptsValidNumericFormatsAndBlankOptionalFields() {
        Result valid = f.validate(f.row("IND", "DEU", "2025", "M", "85", "1,000.00", "1,200.500", "50"));
        assertTrue(valid.valid());
        assertEquals(new BigDecimal("1000.00"), valid.row().tradeValue());
        assertEquals(new BigDecimal("1200.500"), valid.row().netWeight());
        assertEquals(new BigDecimal("50"), valid.row().quantity());

        Result blankOptional = f.validate(f.row("IND", "CHN", "2025", "X", "85", "100", "   ", ""));
        assertTrue(blankOptional.valid());
        assertNull(blankOptional.row().netWeight());
        assertNull(blankOptional.row().quantity());
    }

    @Test
    void requiresTradeValue() {
        Result blank = f.validate(f.row("IND", "DEU", "2025", "X", "85", ""));
        assertSingleIssue(blank, "trade_value_usd", "REQUIRED");

        Result spaces = f.validate(f.row("IND", "DEU", "2025", "X", "85", "   "));
        assertSingleIssue(spaces, "trade_value_usd", "REQUIRED");
    }

    @Test
    void rejectsNonNumericTradeValue() {
        Result result = f.validate(f.row("IND", "DEU", "2025", "X", "85", "not-a-number"));
        assertSingleIssue(result, "trade_value_usd", "INVALID_NUMBER");
    }

    @Test
    void rejectsNegativeNumericValues() {
        assertSingleIssue(f.validate(f.row("IND", "DEU", "2025", "X", "85", "-1")),
                "trade_value_usd", "NEGATIVE_VALUE");
        assertSingleIssue(f.validate(f.row("IND", "DEU", "2025", "X", "85", "100", "-0.5", "")),
                "net_weight", "NEGATIVE_VALUE");
        assertSingleIssue(f.validate(f.row("IND", "DEU", "2025", "X", "85", "100", "", "-2")),
                "quantity", "NEGATIVE_VALUE");
    }

    @Test
    void rejectsNonNumericOptionalNumericFields() {
        assertSingleIssue(f.validate(f.row("IND", "DEU", "2025", "X", "85", "100", "heavy", "")),
                "net_weight", "INVALID_NUMBER");
        assertSingleIssue(f.validate(f.row("IND", "DEU", "2025", "X", "85", "100", "", "1.2.3")),
                "quantity", "INVALID_NUMBER");
    }

    private static void assertSingleIssue(Result result, String field, String code) {
        assertFalse(result.valid());
        assertNull(result.row());
        assertFalse(result.duplicate());
        assertEquals(1, result.issues().size());
        Issue issue = result.issues().get(0);
        assertEquals(field, issue.field());
        assertEquals(code, issue.code());
        assertEquals("ERROR", issue.severity());
    }
}

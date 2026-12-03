package bg.laptops.tracker.parser;

import bg.laptops.tracker.config.SearchCriteria;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PriceParserTest {

    private final PriceParser parser = new PriceParser(SearchCriteria.defaults());

    private BigDecimal parse(String text) {
        return parser.parsePrice(text).orElse(null);
    }

    @Test
    void parsesDifferentNumberFormats() {
        assertEquals(1299.99, PriceParser.toNumber("1 299,99"));
        assertEquals(1299.0, PriceParser.toNumber("1.299,00"));
        assertEquals(1299.5, PriceParser.toNumber("1,299.50"));
        assertEquals(1299.0, PriceParser.toNumber("1.299"));
        assertEquals(849.99, PriceParser.toNumber("849.99"));
        assertNull(PriceParser.toNumber(".,"));
    }

    @Test
    void takesLowestPriceAsCurrentWhenOldPriceIsShown() {
        assertEquals(new BigDecimal("899.00"), parse("Лаптоп X 1 099.00 € 899.00 €"));
    }

    @Test
    void convertsLevaToEuro() {
        // 1955.83 лв. = 1000.00 €
        assertEquals(new BigDecimal("1000.00"), parse("Цена: 1 955,83 лв."));
    }

    @Test
    void ignoresInstallmentsAndDifferences() {
        assertEquals(new BigDecimal("899.99"), parse("899.99 € или за 25 € вноска"));
        assertEquals(new BigDecimal("899.99"), parse("899.99 € разлика 120 €"));
    }

    @Test
    void joinsSplitCents() {
        assertEquals("899.00 €", PriceParser.fixText("899 .00 €"));
        assertEquals(new BigDecimal("899.00"), parse("Цена 899 .00 €"));
    }

    @Test
    void ignoresPricesBelowMinimum() {
        assertTrue(parser.parsePrice("Чанта за лаптоп 29.99 €").isEmpty());
    }

    @Test
    void returnsEmptyWhenNoPrice() {
        assertTrue(parser.parsePrice("Лаптоп без цена").isEmpty());
    }

    @Test
    void handlesEmptyAndGarbageInput() {
        assertTrue(parser.parsePrice("").isEmpty());
        assertTrue(parser.parsePrice("€ € €").isEmpty());
        assertTrue(parser.eurPrices("цена по договаряне").isEmpty());
    }

    @Test
    void ignoresDiscountsShownWithMinusSign() {
        assertEquals(new BigDecimal("899.00"), parse("-120 € 899.00 €"));
    }
}

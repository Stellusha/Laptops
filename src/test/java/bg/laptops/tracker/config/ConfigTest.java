package bg.laptops.tracker.config;

import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigTest {

    private static String messageFor(Map<String, String> env) {
        return assertThrows(ConfigException.class, () -> AppConfig.from(env)).getMessage();
    }

    @Test
    void emptyEnvironmentGivesDocumentedDefaults() {
        AppConfig config = AppConfig.from(Map.of());
        assertEquals(16, config.criteria().minRamGb());
        assertEquals(500, config.criteria().minSsdGb());
        assertEquals(LocalTime.of(7, 0), config.runAt());
        assertEquals(7, config.comparisonDays());
        assertEquals(8080, config.httpPort());
        assertTrue(config.schedulerEnabled());
        assertFalse(config.emailConfigured());
        assertFalse(config.telegramConfigured());
    }

    @Test
    void valuesFromEnvironmentOverrideDefaults() {
        AppConfig config = AppConfig.from(Map.of("MIN_RAM_GB", "32", "RUN_AT", "06:30", "SMTP_USER", "a@b.bg",
                "SMTP_PASS", "x", "SCHEDULER_ENABLED", "false"));
        assertEquals(32, config.criteria().minRamGb());
        assertEquals(LocalTime.of(6, 30), config.runAt());
        assertTrue(config.emailConfigured());
        assertEquals("a@b.bg", config.mailTo(), "без MAIL_TO имейлът отива до SMTP_USER");
        assertFalse(config.schedulerEnabled());
    }

    @Test
    void nonNumericValueIsRejectedWithVariableName() {
        assertTrue(messageFor(Map.of("MIN_RAM_GB", "abc")).contains("MIN_RAM_GB"));
    }

    @Test
    void outOfRangeValuesAreRejected() {
        assertTrue(messageFor(Map.of("HTTP_PORT", "70000")).contains("HTTP_PORT"));
        assertTrue(messageFor(Map.of("COMPARISON_DAYS", "0")).contains("COMPARISON_DAYS"));
        assertTrue(messageFor(Map.of("MIN_SSD_GB", "-5")).contains("MIN_SSD_GB"));
    }

    @Test
    void maxPriceMustBeGreaterThanMinPrice() {
        assertTrue(messageFor(Map.of("MIN_PRICE", "900", "MAX_PRICE", "500")).contains("MAX_PRICE"));
    }

    @Test
    void badTimeAndZoneAreRejected() {
        assertTrue(messageFor(Map.of("RUN_AT", "7pm")).contains("RUN_AT"));
        assertTrue(messageFor(Map.of("TZ_NAME", "Mars/Olympus")).contains("TZ_NAME"));
    }

    @Test
    void catalogContainsFlipAndAllShopCodesAreUnique() {
        var codes = ShopCatalog.defaults().stream().map(ShopDefinition::code).toList();
        assertTrue(codes.contains("flip"));
        assertEquals(codes.size(), codes.stream().distinct().count());
    }

    @Test
    void enabledShopsRestrictsTheCatalog() {
        var shops = AppConfig.from(Map.of("ENABLED_SHOPS", " ardes , flip ")).shops();
        assertEquals(java.util.List.of("ardes", "flip"), shops.stream().map(ShopDefinition::code).toList());
        assertEquals(ShopCatalog.defaults().size(), AppConfig.from(Map.of("ENABLED_SHOPS", " ")).shops().size());
    }

    @Test
    void unknownShopInEnabledShopsIsRejectedAndListsValidOnes() {
        String message = messageFor(Map.of("ENABLED_SHOPS", "ardes,emag"));
        assertTrue(message.contains("emag") && message.contains("technopolis"));
    }
}

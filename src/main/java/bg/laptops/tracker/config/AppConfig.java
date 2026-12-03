package bg.laptops.tracker.config;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Настройки на приложението. Четат се от променливи на средата (виж .env.example). */
public record AppConfig(
        String dbUrl,
        String dbUser,
        String dbPassword,
        SearchCriteria criteria,
        List<ShopDefinition> shops,
        long fetchDelayMs,
        Path specCacheFile,
        String telegramToken,
        String telegramChatId,
        String smtpHost,
        int smtpPort,
        String smtpUser,
        String smtpPassword,
        String mailTo,
        int reportTopN,
        int comparisonDays,
        LocalTime runAt,
        ZoneId zone,
        int httpPort,
        boolean schedulerEnabled) {

    private static final int DEFAULT_FETCH_DELAY_MS = 1500;
    private static final int DEFAULT_SMTP_PORT = 465;
    private static final int DEFAULT_REPORT_TOP_N = 15;
    private static final int DEFAULT_COMPARISON_DAYS = 7;
    private static final int DEFAULT_HTTP_PORT = 8080;
    private static final int MAX_COMPARISON_DAYS = 90;
    private static final int MAX_PORT = 65_535;

    public static AppConfig fromEnv() {
        return from(System.getenv());
    }

    /** Чете и ПРОВЕРЯВА настройките; при грешка хвърля {@link ConfigException} с ясно съобщение. */
    public static AppConfig from(Map<String, String> env) {
        SearchCriteria d = SearchCriteria.defaults();
        SearchCriteria criteria = new SearchCriteria(
                d.screenMin(), d.screenMax(),
                positive(env, "MIN_RAM_GB", d.minRamGb()),
                positive(env, "MIN_SSD_GB", d.minSsdGb()),
                BigDecimal.valueOf(positive(env, "MIN_PRICE", d.minPrice().intValue())),
                BigDecimal.valueOf(positive(env, "MAX_PRICE", d.maxPrice().intValue())),
                d.eurRate());
        if (criteria.maxPrice().compareTo(criteria.minPrice()) <= 0) {
            throw new ConfigException("MAX_PRICE (" + criteria.maxPrice() + ") трябва да е по-голяма от MIN_PRICE ("
                    + criteria.minPrice() + ")");
        }
        String smtpUser = env.get("SMTP_USER");
        return new AppConfig(
                str(env, "DB_URL", "jdbc:postgresql://localhost:5432/laptops"),
                str(env, "DB_USER", "laptops"),
                str(env, "DB_PASSWORD", "laptops"),
                criteria,
                enabledShops(env),
                intInRange(env, "FETCH_DELAY_MS", DEFAULT_FETCH_DELAY_MS, 0, Integer.MAX_VALUE),
                Path.of(str(env, "SPEC_CACHE", "spec_cache.txt")),
                env.get("TG_TOKEN"),
                env.get("TG_CHAT"),
                str(env, "SMTP_HOST", "smtp.gmail.com"),
                intInRange(env, "SMTP_PORT", DEFAULT_SMTP_PORT, 1, MAX_PORT),
                smtpUser,
                env.get("SMTP_PASS"),
                env.getOrDefault("MAIL_TO", smtpUser),
                positive(env, "REPORT_TOP_N", DEFAULT_REPORT_TOP_N),
                intInRange(env, "COMPARISON_DAYS", DEFAULT_COMPARISON_DAYS, 1, MAX_COMPARISON_DAYS),
                time(env, "RUN_AT", "07:00"),
                zone(env, "TZ_NAME", "Europe/Sofia"),
                intInRange(env, "HTTP_PORT", DEFAULT_HTTP_PORT, 1, MAX_PORT),
                !"false".equalsIgnoreCase(env.getOrDefault("SCHEDULER_ENABLED", "true")));
    }

    public boolean telegramConfigured() {
        return notBlank(telegramToken) && notBlank(telegramChatId);
    }

    public boolean emailConfigured() {
        return notBlank(smtpUser) && notBlank(smtpPassword) && notBlank(mailTo);
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    /** ENABLED_SHOPS="ardes,ozone" ограничава магазините; празно / липсва = всички. */
    private static List<ShopDefinition> enabledShops(Map<String, String> env) {
        List<ShopDefinition> all = ShopCatalog.defaults();
        String raw = env.get("ENABLED_SHOPS");
        if (raw == null || raw.isBlank()) {
            return all;
        }
        List<String> wanted = Arrays.stream(raw.split(",")).map(String::trim).filter(c -> !c.isEmpty()).toList();
        List<String> known = all.stream().map(ShopDefinition::code).toList();
        for (String code : wanted) {
            if (!known.contains(code)) {
                throw new ConfigException("ENABLED_SHOPS съдържа непознат магазин '" + code
                        + "'. Налични: " + String.join(", ", known));
            }
        }
        return all.stream().filter(shop -> wanted.contains(shop.code())).toList();
    }

    private static String str(Map<String, String> env, String key, String def) {
        String v = env.get(key);
        return v == null || v.isBlank() ? def : v.trim();
    }

    private static int positive(Map<String, String> env, String key, int def) {
        return intInRange(env, key, def, 1, Integer.MAX_VALUE);
    }

    private static int intInRange(Map<String, String> env, String key, int def, int min, int max) {
        String raw = env.get(key);
        if (raw == null || raw.isBlank()) {
            return def;
        }
        int value;
        try {
            value = Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            throw new ConfigException(key + " трябва да е цяло число, а е: '" + raw + "'");
        }
        if (value < min || value > max) {
            throw new ConfigException(key + " трябва да е между " + min + " и "
                    + (max == Integer.MAX_VALUE ? "безкрайност" : String.valueOf(max)) + ", а е: " + value);
        }
        return value;
    }

    private static LocalTime time(Map<String, String> env, String key, String def) {
        String raw = str(env, key, def);
        try {
            return LocalTime.parse(raw);
        } catch (DateTimeParseException e) {
            throw new ConfigException(key + " трябва да е час във формат ЧЧ:ММ (напр. 07:00), а е: '" + raw + "'");
        }
    }

    private static ZoneId zone(Map<String, String> env, String key, String def) {
        String raw = str(env, key, def);
        try {
            return ZoneId.of(raw);
        } catch (DateTimeException e) {
            throw new ConfigException(key + " не е валидна часова зона (напр. Europe/Sofia): '" + raw + "'");
        }
    }
}

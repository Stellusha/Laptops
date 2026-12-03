package bg.laptops.tracker.config;

import java.math.BigDecimal;

/** Какви лаптопи търсим: размер на екрана, минимална памет и ценови диапазон (в евро). */
public record SearchCriteria(
        double screenMin,
        double screenMax,
        int minRamGb,
        int minSsdGb,
        BigDecimal minPrice,
        BigDecimal maxPrice,
        BigDecimal eurRate) {

    /** Фиксиран курс на еврото към лева. */
    public static final BigDecimal BGN_PER_EUR = new BigDecimal("1.95583");

    private static final double DEFAULT_SCREEN_MIN = 14.0;
    private static final double DEFAULT_SCREEN_MAX = 14.99;
    private static final int DEFAULT_MIN_RAM_GB = 16;
    private static final int DEFAULT_MIN_SSD_GB = 500;
    private static final int DEFAULT_MIN_PRICE_EUR = 300;
    private static final int DEFAULT_MAX_PRICE_EUR = 1200;

    public static SearchCriteria defaults() {
        return new SearchCriteria(DEFAULT_SCREEN_MIN, DEFAULT_SCREEN_MAX, DEFAULT_MIN_RAM_GB, DEFAULT_MIN_SSD_GB,
                BigDecimal.valueOf(DEFAULT_MIN_PRICE_EUR), BigDecimal.valueOf(DEFAULT_MAX_PRICE_EUR), BGN_PER_EUR);
    }

    public String description() {
        return "екран %s\"-%s\", RAM >= %d GB, SSD >= %d GB, цена %s-%s €".formatted(
                inch(screenMin), inch(screenMax), minRamGb, minSsdGb,
                minPrice.toPlainString(), maxPrice.toPlainString());
    }

    private static String inch(double value) {
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }
}

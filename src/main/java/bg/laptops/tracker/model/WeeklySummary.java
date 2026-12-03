package bg.laptops.tracker.model;

import java.math.BigDecimal;
import java.util.List;

/** Обобщение на сравнението за период: колко лаптопа поевтиняват / поскъпват и статистика по магазини. */
public record WeeklySummary(
        int days,
        int laptops,
        long drops,
        long rises,
        long unchanged,
        long newLaptops,
        BigDecimal cheapest,
        List<ShopSummary> shops) {

    /** Статистика за един магазин. */
    public record ShopSummary(String shop, int laptops, BigDecimal avgPrice, BigDecimal avgChangePct) {
    }
}

package bg.laptops.tracker.model;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Седмично сравнение на цената на един лаптоп: текуща цена срещу цената отпреди N дни
 * плюс минимум / максимум / средна стойност за периода.
 */
public record PriceComparison(
        long laptopId,
        String shopCode,
        String name,
        String url,
        BigDecimal currentPrice,
        LocalDate currentDate,
        BigDecimal baselinePrice,
        LocalDate baselineDate,
        BigDecimal minPrice,
        BigDecimal maxPrice,
        BigDecimal avgPrice,
        BigDecimal change,
        BigDecimal changePct,
        Trend trend,
        int daysTracked) {
}

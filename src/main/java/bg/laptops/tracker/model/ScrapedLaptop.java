package bg.laptops.tracker.model;

import java.math.BigDecimal;

/** Лаптоп, намерен при обхождане на магазин (цената е в евро). */
public record ScrapedLaptop(String shopCode, String url, String name, BigDecimal price) {
}

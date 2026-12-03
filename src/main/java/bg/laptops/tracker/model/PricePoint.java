package bg.laptops.tracker.model;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Цена на лаптоп към дадена дата (дневна снимка). */
public record PricePoint(LocalDate date, BigDecimal price) {
}

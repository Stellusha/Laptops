package bg.laptops.tracker.model;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Събитие по цена: нов лаптоп, спад или повишение спрямо предишния запис. */
public record PriceEvent(
        EventType type,
        long laptopId,
        String shopCode,
        String name,
        String url,
        BigDecimal oldPrice,     // null за NEW
        BigDecimal newPrice,
        boolean lowestEver,
        LocalDate date) {

    /** Четимо съобщение (използва се от конзолата, Telegram и имейла). */
    public String message() {
        return switch (type) {
            case NEW -> "🆕 %s%n%s € (%s)%n%s".formatted(name, newPrice, shopCode, url);
            case DROP -> "📉 %s%n%s → %s €%s (%s)%n%s".formatted(name, oldPrice, newPrice,
                    lowestEver ? " (най-ниска досега!)" : "", shopCode, url);
            case RISE -> "📈 %s%n%s → %s € (%s)%n%s".formatted(name, oldPrice, newPrice, shopCode, url);
        };
    }
}

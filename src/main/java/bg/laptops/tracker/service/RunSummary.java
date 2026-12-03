package bg.laptops.tracker.service;

import bg.laptops.tracker.model.EventType;
import bg.laptops.tracker.model.PriceEvent;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Обобщение на едно пускане: колко лаптопа са намерени по магазини и какви събития са възникнали. */
public record RunSummary(LocalDate date, Map<String, Integer> foundPerShop, List<PriceEvent> events) {

    public int totalFound() {
        return foundPerShop.values().stream().mapToInt(Integer::intValue).sum();
    }

    public long count(EventType type) {
        return events.stream().filter(e -> e.type() == type).count();
    }
}

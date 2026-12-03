package bg.laptops.tracker.service;

import bg.laptops.tracker.model.EventType;
import bg.laptops.tracker.model.PriceEvent;
import bg.laptops.tracker.model.ScrapedLaptop;
import bg.laptops.tracker.repository.InMemoryPriceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrackingServiceTest {

    private static final LocalDate D1 = LocalDate.of(2026, 11, 1);

    private InMemoryPriceRepository repo;
    private List<PriceEvent> notified;
    private TrackingService service;

    @BeforeEach
    void setUp() {
        repo = new InMemoryPriceRepository();
        notified = new ArrayList<>();
        service = new TrackingService(List.of(), repo, notified::add, Clock.systemUTC());
    }

    private Optional<PriceEvent> seen(int dayOffset, String price) {
        return service.process(new ScrapedLaptop("ardes", "https://a/1", "Lenovo", new BigDecimal(price)),
                D1.plusDays(dayOffset));
    }

    @Test
    void firstSightingIsNewEvent() {
        PriceEvent e = seen(0, "900.00").orElseThrow();
        assertEquals(EventType.NEW, e.type());
        assertEquals(1, notified.size());
    }

    @Test
    void rerunOnSameDayDoesNotNotifyTwice() {
        seen(0, "900.00");
        assertTrue(seen(0, "900.00").isEmpty());
        assertEquals(1, notified.size());
    }

    @Test
    void detectsDropWithLowestEverFlag() {
        seen(0, "900.00");
        PriceEvent drop = seen(1, "850.00").orElseThrow();
        assertEquals(EventType.DROP, drop.type());
        assertEquals(new BigDecimal("900.00"), drop.oldPrice());
        assertTrue(drop.lowestEver());
    }

    @Test
    void dropAboveHistoricLowIsNotLowestEver() {
        seen(0, "900.00");
        seen(1, "800.00");
        seen(2, "950.00");
        PriceEvent drop = seen(3, "900.00").orElseThrow();
        assertEquals(EventType.DROP, drop.type());
        assertFalse(drop.lowestEver());
    }

    @Test
    void detectsRiseAndIgnoresUnchangedPrice() {
        seen(0, "900.00");
        assertEquals(EventType.RISE, seen(1, "950.00").orElseThrow().type());
        assertTrue(seen(2, "950.00").isEmpty());
    }

    @Test
    void storesOneSnapshotPerDay() {
        seen(0, "900.00");
        seen(0, "890.00");           // втори запис за същия ден презаписва
        seen(1, "880.00");
        var history = repo.history(1, 7, D1.plusDays(1));
        assertEquals(2, history.size());
        assertEquals(0, history.get(0).price().compareTo(new BigDecimal("890.00")));
    }

    @Test
    void eventMessageIsReadable() {
        seen(0, "900.00");
        PriceEvent drop = seen(1, "850.00").orElseThrow();
        String msg = drop.message();
        assertTrue(msg.contains("900.00 → 850.00") && msg.contains("най-ниска досега"));
    }
}

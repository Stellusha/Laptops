package bg.laptops.tracker.service;

import bg.laptops.tracker.model.EventType;
import bg.laptops.tracker.model.PriceEvent;
import bg.laptops.tracker.model.ScrapedLaptop;
import bg.laptops.tracker.model.StoredLaptop;
import bg.laptops.tracker.notify.Notifier;
import bg.laptops.tracker.repository.PriceRepository;
import bg.laptops.tracker.scraper.ScrapeResult;
import bg.laptops.tracker.scraper.ShopScraper;
import bg.laptops.tracker.util.Log;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Едно пълно пускане: обхожда всички магазини, записва дневните цени, открива спадове / повишения
 * / нови лаптопи и известява за тях.
 */
public class TrackingService {

    private final List<ShopScraper> scrapers;
    private final PriceRepository repository;
    private final Notifier notifier;
    private final Clock clock;

    public TrackingService(List<ShopScraper> scrapers, PriceRepository repository, Notifier notifier, Clock clock) {
        this.scrapers = List.copyOf(scrapers);
        this.repository = repository;
        this.notifier = notifier;
        this.clock = clock;
    }

    public RunSummary runOnce() {
        LocalDate today = LocalDate.now(clock);
        Map<String, Integer> foundPerShop = new LinkedHashMap<>();
        List<PriceEvent> events = new ArrayList<>();

        for (ShopScraper scraper : scrapers) {
            ScrapeResult result;
            try {
                result = scraper.scrape();
            } catch (RuntimeException e) {
                Log.error("[%s] обхождането се провали: %s", scraper.code(), e.getMessage());
                foundPerShop.put(scraper.code(), 0);
                continue;
            }
            foundPerShop.put(scraper.code(), result.laptops().size());
            for (ScrapedLaptop laptop : result.laptops()) {
                process(laptop, today).ifPresent(events::add);
            }
        }
        return new RunSummary(today, foundPerShop, events);
    }

    /** Записва цената за деня и връща събитие, ако има такова (и то е ново). */
    Optional<PriceEvent> process(ScrapedLaptop laptop, LocalDate today) {
        StoredLaptop stored = repository.upsertLaptop(laptop, today);
        Optional<BigDecimal> previous = repository.findPriceBefore(stored.id(), today);
        Optional<BigDecimal> lowest = repository.findLowestPrice(stored.id());
        repository.saveSnapshot(stored.id(), today, laptop.price());

        PriceEvent event = detect(stored, laptop, previous, lowest, today);
        if (event == null) {
            return Optional.empty();
        }
        if (repository.saveEvent(event)) {
            notifier.onEvent(event);
            return Optional.of(event);
        }
        return Optional.empty();
    }

    private static PriceEvent detect(StoredLaptop stored, ScrapedLaptop laptop,
                                     Optional<BigDecimal> previous, Optional<BigDecimal> lowest, LocalDate today) {
        BigDecimal price = laptop.price();
        if (previous.isEmpty()) {
            return new PriceEvent(EventType.NEW, stored.id(), laptop.shopCode(), laptop.name(), laptop.url(),
                    null, price, false, today);
        }
        int cmp = price.compareTo(previous.get());
        if (cmp < 0) {
            boolean lowestEver = lowest.isEmpty() || price.compareTo(lowest.get()) < 0;
            return new PriceEvent(EventType.DROP, stored.id(), laptop.shopCode(), laptop.name(), laptop.url(),
                    previous.get(), price, lowestEver, today);
        }
        if (cmp > 0) {
            return new PriceEvent(EventType.RISE, stored.id(), laptop.shopCode(), laptop.name(), laptop.url(),
                    previous.get(), price, false, today);
        }
        return null;
    }
}

package bg.laptops.tracker.service;

import bg.laptops.tracker.model.PriceComparison;
import bg.laptops.tracker.model.Trend;
import bg.laptops.tracker.repository.InMemoryPriceRepository;
import bg.laptops.tracker.util.Json;
import bg.laptops.tracker.util.UrlUtils;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OtherServicesTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-11-30T10:00:00Z"), ZoneOffset.UTC);

    @Test
    void demoSeederCreatesSevenDayHistoryForEveryDemoLaptop() {
        InMemoryPriceRepository repo = new InMemoryPriceRepository();
        int created = new DemoDataSeeder(repo, clock, 7).seed();
        assertEquals(12, created);

        List<PriceComparison> rows = new ComparisonService(repo, clock).compare(7);
        assertEquals(12, rows.size());
        assertTrue(rows.stream().allMatch(r -> r.daysTracked() == 8), "8 снимки: T-7 ... днес");
        assertTrue(rows.stream().allMatch(r -> r.trend() != Trend.NEW));
        assertTrue(rows.stream().allMatch(r -> r.name().startsWith(DemoDataSeeder.DEMO_PREFIX)));
        assertTrue(rows.stream().anyMatch(r -> r.trend() == Trend.DOWN));
    }

    @Test
    void demoSeederIsIdempotent() {
        InMemoryPriceRepository repo = new InMemoryPriceRepository();
        new DemoDataSeeder(repo, clock, 7).seed();
        var before = new ComparisonService(repo, clock).compare(7);
        new DemoDataSeeder(repo, clock, 7).seed();
        assertEquals(12, repo.laptopCount());
        assertEquals(before.size(), new ComparisonService(repo, clock).compare(7).size());
    }

    @Test
    void reportListsDropsRisesAndCheapest() {
        InMemoryPriceRepository repo = new InMemoryPriceRepository();
        new DemoDataSeeder(repo, clock, 7).seed();
        var all = new ComparisonService(repo, clock).compare(7);
        Report report = new ReportService(5, "тест").build(LocalDate.of(2026, 11, 30), 7, all, List.of());
        assertTrue(report.text().contains("Най-евтини в момента"));
        assertTrue(report.html().contains("<table"));
        assertTrue(report.subject().startsWith("Лаптопи"));
    }

    @Test
    void biggestDropsAreSortedMostNegativeFirst() {
        InMemoryPriceRepository repo = new InMemoryPriceRepository();
        new DemoDataSeeder(repo, clock, 7).seed();
        var drops = ComparisonService.biggestDrops(new ComparisonService(repo, clock).compare(7), 3);
        for (int i = 1; i < drops.size(); i++) {
            assertTrue(drops.get(i - 1).changePct().compareTo(drops.get(i).changePct()) <= 0);
        }
    }

    @Test
    void schedulerComputesDelayToNextRun() {
        ZoneId sofia = ZoneId.of("Europe/Sofia");
        ZonedDateTime beforeRun = ZonedDateTime.of(2026, 11, 30, 6, 0, 0, 0, sofia);
        ZonedDateTime afterRun = ZonedDateTime.of(2026, 11, 30, 8, 0, 0, 0, sofia);
        assertEquals(Duration.ofHours(1), DailyScheduler.delayUntilNext(beforeRun, LocalTime.of(7, 0)));
        assertEquals(Duration.ofHours(23), DailyScheduler.delayUntilNext(afterRun, LocalTime.of(7, 0)));
    }

    @Test
    void jsonEscapesAndSerializes() {
        String json = Json.write(Map.of("name", "Лаптоп \"X\"\nред", "price", new java.math.BigDecimal("12.50"),
                "ok", true, "list", List.of(1, 2)));
        assertTrue(json.contains("\\\"X\\\"") && json.contains("\\n"));
        assertTrue(json.contains("12.50") && json.contains("[1,2]") && json.contains("true"));
        assertEquals("null", Json.write(null));
    }

    @Test
    void urlHelpers() {
        assertEquals("https://s.t/product/1", UrlUtils.resolveClean("https://s.t/list", "/product/1?x=1#a").orElseThrow());
        assertEquals("https://s.t/l?a=1&page=3", UrlUtils.withParam("https://s.t/l?a=1&page=2", "page", 3));
        assertEquals("https://s.t/l?page=2", UrlUtils.withParam("https://s.t/l", "page", 2));
    }

    @Test
    void summaryCountsEveryLaptopExactlyOnceAndGroupsByShop() {
        InMemoryPriceRepository repo = new InMemoryPriceRepository();
        new DemoDataSeeder(repo, clock, 7).seed();
        var service = new ComparisonService(repo, clock);
        var summary = service.summary(7);

        assertEquals(12, summary.laptops());
        assertEquals(12, summary.drops() + summary.rises() + summary.unchanged() + summary.newLaptops());
        assertEquals(6, summary.shops().size());
        assertEquals(12, summary.shops().stream().mapToInt(s -> s.laptops()).sum());
        var cheapest = service.compare(7).stream().map(PriceComparison::currentPrice)
                .min(java.math.BigDecimal::compareTo).orElseThrow();
        assertEquals(0, cheapest.compareTo(summary.cheapest()));
    }

    @Test
    void summaryOfEmptyDatabaseIsEmptyNotAnError() {
        var summary = new ComparisonService(new InMemoryPriceRepository(), clock).summary(7);
        assertEquals(0, summary.laptops());
        assertTrue(summary.shops().isEmpty());
        assertEquals(null, summary.cheapest());
    }
}

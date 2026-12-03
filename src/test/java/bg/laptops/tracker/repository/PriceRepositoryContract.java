package bg.laptops.tracker.repository;

import bg.laptops.tracker.model.EventType;
import bg.laptops.tracker.model.PriceComparison;
import bg.laptops.tracker.model.PricePoint;
import bg.laptops.tracker.model.ScrapedLaptop;
import bg.laptops.tracker.model.StoredLaptop;
import bg.laptops.tracker.model.Trend;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Общ набор тестове за всяка имплементация на {@link PriceRepository}.
 * Гарантира, че in-memory версията и PostgreSQL версията (SQL функцията) се държат ЕДНАКВО.
 */
public abstract class PriceRepositoryContract {

    protected static final LocalDate TODAY = LocalDate.of(2026, 11, 30);

    protected PriceRepository repo;

    protected abstract PriceRepository createEmptyRepository();

    @BeforeEach
    void setUp() {
        repo = createEmptyRepository();
    }

    private static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }

    private StoredLaptop laptop(String shop, String url) {
        return repo.upsertLaptop(new ScrapedLaptop(shop, url, "Модел " + url, bd("100.00")), TODAY);
    }

    private void snap(StoredLaptop l, int daysAgo, String price) {
        repo.saveSnapshot(l.id(), TODAY.minusDays(daysAgo), bd(price));
    }

    @Test
    void upsertReportsCreatedOnlyOnce() {
        StoredLaptop first = repo.upsertLaptop(new ScrapedLaptop("ardes", "https://a/1", "Старо име", bd("500")), TODAY);
        StoredLaptop second = repo.upsertLaptop(new ScrapedLaptop("ardes", "https://a/1", "Ново име", bd("500")), TODAY);
        assertTrue(first.created());
        assertFalse(second.created());
        assertEquals(first.id(), second.id());
    }

    @Test
    void priceBeforeIsStrictAndLowestIsMinimum() {
        StoredLaptop l = laptop("ardes", "https://a/1");
        snap(l, 3, "900.00");
        snap(l, 2, "850.00");
        snap(l, 0, "870.00");
        assertEquals(bd("850.00"), repo.findPriceBefore(l.id(), TODAY).orElseThrow().setScale(2));
        assertTrue(repo.findPriceBefore(l.id(), TODAY.minusDays(3)).isEmpty());
        assertEquals(bd("850.00"), repo.findLowestPrice(l.id()).orElseThrow().setScale(2));
    }

    @Test
    void snapshotIsOverwrittenButIfAbsentKeepsOriginal() {
        StoredLaptop l = laptop("ardes", "https://a/1");
        repo.saveSnapshot(l.id(), TODAY, bd("700.00"));
        repo.saveSnapshot(l.id(), TODAY, bd("650.00"));
        assertFalse(repo.saveSnapshotIfAbsent(l.id(), TODAY, bd("999.00")));
        assertTrue(repo.saveSnapshotIfAbsent(l.id(), TODAY.minusDays(1), bd("710.00")));
        List<PricePoint> history = repo.history(l.id(), 7, TODAY);
        assertEquals(2, history.size());
        assertEquals(bd("650.00"), history.get(1).price().setScale(2));
    }

    @Test
    void eventIsReportedAsNewOnlyWhenPriceChanges() {
        StoredLaptop l = laptop("ardes", "https://a/1");
        var drop = InMemoryPriceRepository.event(EventType.DROP, l.id(), TODAY, "900.00", "800.00");
        var sameAgain = InMemoryPriceRepository.event(EventType.DROP, l.id(), TODAY, "900.00", "800.00");
        var lower = InMemoryPriceRepository.event(EventType.DROP, l.id(), TODAY, "900.00", "780.00");
        assertTrue(repo.saveEvent(drop));
        assertFalse(repo.saveEvent(sameAgain));
        assertTrue(repo.saveEvent(lower));
        assertEquals(bd("780.00"), repo.recentEvents(10).get(0).newPrice().setScale(2));
    }

    @Test
    void weeklyComparisonComputesBaselineMinMaxAvgAndTrend() {
        // A: цена отпреди 8 дни (преди границата T-7) -> базата е тя
        StoredLaptop a = laptop("ardes", "https://a/A");
        snap(a, 8, "100.00");
        snap(a, 5, "90.00");
        snap(a, 2, "95.00");
        snap(a, 0, "80.00");
        // B: проследяван само днес -> NEW
        StoredLaptop b = laptop("ozone", "https://o/B");
        snap(b, 0, "500.00");
        // C: проследяван от 3 дни -> базата е най-ранната налична снимка
        StoredLaptop c = laptop("pic", "https://p/C");
        snap(c, 3, "50.00");
        snap(c, 0, "55.00");
        // D: цената не се е променила
        StoredLaptop d = laptop("ardes", "https://a/D");
        snap(d, 7, "300.00");
        snap(d, 0, "300.00");
        // E: вече не се среща (последна снимка преди 5 дни) -> изключен
        StoredLaptop e = laptop("ardes", "https://a/E");
        snap(e, 5, "700.00");

        List<PriceComparison> result = repo.compare(7, TODAY);
        assertEquals(4, result.size(), "лаптоп E не трябва да е в резултата");

        PriceComparison ra = find(result, a);
        assertEquals(bd("80.00"), ra.currentPrice().setScale(2));
        assertEquals(bd("100.00"), ra.baselinePrice().setScale(2));
        assertEquals(TODAY.minusDays(8), ra.baselineDate());
        assertEquals(bd("80.00"), ra.minPrice().setScale(2));
        assertEquals(bd("95.00"), ra.maxPrice().setScale(2));
        assertEquals(bd("88.33"), ra.avgPrice().setScale(2));
        assertEquals(bd("-20.00"), ra.change().setScale(2));
        assertEquals(bd("-20.00"), ra.changePct().setScale(2));
        assertEquals(Trend.DOWN, ra.trend());
        assertEquals(3, ra.daysTracked());

        assertEquals(Trend.NEW, find(result, b).trend());
        assertEquals(1, find(result, b).daysTracked());

        PriceComparison rc = find(result, c);
        assertEquals(Trend.UP, rc.trend());
        assertEquals(bd("10.00"), rc.changePct().setScale(2));
        assertEquals(TODAY.minusDays(3), rc.baselineDate());

        PriceComparison rd = find(result, d);
        assertEquals(Trend.SAME, rd.trend());
        assertEquals(bd("0.00"), rd.changePct().setScale(2));
    }

    @Test
    void comparisonPeriodIsConfigurable() {
        StoredLaptop a = laptop("ardes", "https://a/A");
        snap(a, 20, "300.00");
        snap(a, 10, "200.00");
        snap(a, 3, "150.00");
        snap(a, 0, "160.00");
        // 7 дни: последната снимка към/преди T-7 е тази отпреди 10 дни
        assertEquals(bd("200.00"), find(repo.compare(7, TODAY), a).baselinePrice().setScale(2));
        // 14 дни: последната снимка към/преди T-14 е тази отпреди 20 дни
        assertEquals(bd("300.00"), find(repo.compare(14, TODAY), a).baselinePrice().setScale(2));
        // 2 дни: има снимка преди T-2 (тази от T-3), тя е базата
        assertEquals(bd("150.00"), find(repo.compare(2, TODAY), a).baselinePrice().setScale(2));
    }

    @Test
    void historyReturnsOnlyRequestedWindowInOrder() {
        StoredLaptop a = laptop("ardes", "https://a/A");
        snap(a, 10, "1.00");
        snap(a, 6, "2.00");
        snap(a, 1, "3.00");
        List<PricePoint> h = repo.history(a.id(), 7, TODAY);
        assertEquals(2, h.size());
        assertTrue(h.get(0).date().isBefore(h.get(1).date()));
    }

    private static PriceComparison find(List<PriceComparison> list, StoredLaptop l) {
        return list.stream().filter(c -> c.laptopId() == l.id()).findFirst().orElseThrow();
    }
}

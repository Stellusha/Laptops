package bg.laptops.tracker.service;

import bg.laptops.tracker.model.PriceComparison;
import bg.laptops.tracker.model.PriceEvent;
import bg.laptops.tracker.model.PricePoint;
import bg.laptops.tracker.model.Trend;
import bg.laptops.tracker.model.WeeklySummary;
import bg.laptops.tracker.repository.PriceRepository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** Седмично (или с друг период) сравнение на цените и помощни подреждания. */
public class ComparisonService {

    private final PriceRepository repository;
    private final Clock clock;

    public ComparisonService(PriceRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /** Всички лаптопи в продажба с цена днес спрямо цена отпреди {@code days} дни. */
    public List<PriceComparison> compare(int days) {
        return repository.compare(days, LocalDate.now(clock));
    }

    public List<PricePoint> history(long laptopId, int days) {
        return repository.history(laptopId, days, LocalDate.now(clock));
    }

    public List<PriceEvent> recentEvents(int limit) {
        return repository.recentEvents(limit);
    }

    /** Обобщение за периода: брой по тенденции и средни стойности по магазини. */
    public WeeklySummary summary(int days) {
        List<PriceComparison> all = compare(days);
        Map<String, List<PriceComparison>> byShop = all.stream()
                .collect(Collectors.groupingBy(PriceComparison::shopCode, TreeMap::new, Collectors.toList()));
        List<WeeklySummary.ShopSummary> shops = byShop.entrySet().stream()
                .map(e -> new WeeklySummary.ShopSummary(e.getKey(), e.getValue().size(),
                        average(e.getValue().stream().map(PriceComparison::currentPrice).toList()),
                        average(e.getValue().stream().map(PriceComparison::changePct).toList())))
                .toList();
        return new WeeklySummary(days, all.size(),
                countTrend(all, Trend.DOWN), countTrend(all, Trend.UP),
                countTrend(all, Trend.SAME), countTrend(all, Trend.NEW),
                all.stream().map(PriceComparison::currentPrice).min(BigDecimal::compareTo).orElse(null),
                shops);
    }

    private static long countTrend(List<PriceComparison> all, Trend trend) {
        return all.stream().filter(c -> c.trend() == trend).count();
    }

    private static BigDecimal average(List<BigDecimal> values) {
        if (values.isEmpty()) {
            return BigDecimal.ZERO;
        }
        BigDecimal sum = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(values.size()), 2, RoundingMode.HALF_UP);
    }

    /** Най-големите спадове (в проценти), най-отрицателните първи. */
    public static List<PriceComparison> biggestDrops(List<PriceComparison> all, int n) {
        return all.stream().filter(c -> c.trend() == Trend.DOWN)
                .sorted(Comparator.comparing(PriceComparison::changePct))
                .limit(n).toList();
    }

    /** Най-големите повишения (в проценти). */
    public static List<PriceComparison> biggestRises(List<PriceComparison> all, int n) {
        return all.stream().filter(c -> c.trend() == Trend.UP)
                .sorted(Comparator.comparing(PriceComparison::changePct).reversed())
                .limit(n).toList();
    }

    /** Най-евтините в момента. */
    public static List<PriceComparison> cheapest(List<PriceComparison> all, int n) {
        return all.stream().sorted(Comparator.comparing(PriceComparison::currentPrice))
                .limit(n).toList();
    }
}

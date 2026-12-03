package bg.laptops.tracker.repository;

import bg.laptops.tracker.model.EventType;
import bg.laptops.tracker.model.PriceComparison;
import bg.laptops.tracker.model.PriceEvent;
import bg.laptops.tracker.model.PricePoint;
import bg.laptops.tracker.model.ScrapedLaptop;
import bg.laptops.tracker.model.StoredLaptop;
import bg.laptops.tracker.model.Trend;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/** Тестов двойник на {@link PriceRepository} в паметта. Повтаря правилата на SQL функцията fn_price_comparison. */
public class InMemoryPriceRepository implements PriceRepository {

    private record Row(long id, String shop, String url, String name) {
    }

    private final Map<String, Row> byUrl = new LinkedHashMap<>();
    private final Map<Long, TreeMap<LocalDate, BigDecimal>> snapshots = new HashMap<>();
    private final Map<String, PriceEvent> eventsByKey = new LinkedHashMap<>();
    private final List<PriceEvent> eventLog = new ArrayList<>();
    private long nextId = 1;

    @Override
    public StoredLaptop upsertLaptop(ScrapedLaptop l, LocalDate seenOn) {
        Row existing = byUrl.get(l.url());
        boolean created = existing == null;
        Row row = new Row(created ? nextId++ : existing.id(), l.shopCode(), l.url(), l.name());
        byUrl.put(l.url(), row);
        return new StoredLaptop(row.id(), row.shop(), row.url(), row.name(), created);
    }

    @Override
    public Optional<BigDecimal> findPriceBefore(long laptopId, LocalDate date) {
        var e = snapshots.getOrDefault(laptopId, new TreeMap<>()).lowerEntry(date);
        return Optional.ofNullable(e).map(Map.Entry::getValue);
    }

    @Override
    public Optional<BigDecimal> findLowestPrice(long laptopId) {
        return snapshots.getOrDefault(laptopId, new TreeMap<>()).values().stream().min(BigDecimal::compareTo);
    }

    @Override
    public void saveSnapshot(long laptopId, LocalDate date, BigDecimal price) {
        snapshots.computeIfAbsent(laptopId, k -> new TreeMap<>()).put(date, price);
    }

    @Override
    public boolean saveSnapshotIfAbsent(long laptopId, LocalDate date, BigDecimal price) {
        return snapshots.computeIfAbsent(laptopId, k -> new TreeMap<>()).putIfAbsent(date, price) == null;
    }

    @Override
    public boolean saveEvent(PriceEvent e) {
        String key = e.laptopId() + "|" + e.date() + "|" + e.type();
        PriceEvent old = eventsByKey.get(key);
        if (old != null && old.newPrice().compareTo(e.newPrice()) == 0) {
            return false;
        }
        eventsByKey.put(key, e);
        eventLog.add(e);
        return true;
    }

    @Override
    public List<PriceComparison> compare(int days, LocalDate asOf) {
        LocalDate cutoff = asOf.minusDays(days);
        List<PriceComparison> out = new ArrayList<>();
        for (Row row : byUrl.values()) {
            TreeMap<LocalDate, BigDecimal> upTo = new TreeMap<>(
                    snapshots.getOrDefault(row.id(), new TreeMap<>()).headMap(asOf, true));
            if (upTo.isEmpty()) {
                continue;
            }
            var cur = upTo.lastEntry();
            if (cur.getKey().isBefore(asOf.minusDays(1))) {
                continue;                                   // вече не се среща в магазина
            }
            var base = upTo.floorEntry(cutoff) != null ? upTo.floorEntry(cutoff) : upTo.firstEntry();
            var window = upTo.subMap(cutoff, true, asOf, true).values();
            BigDecimal min = window.stream().min(BigDecimal::compareTo).orElseThrow();
            BigDecimal max = window.stream().max(BigDecimal::compareTo).orElseThrow();
            BigDecimal sum = window.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal avg = sum.divide(BigDecimal.valueOf(window.size()), 2, RoundingMode.HALF_UP);
            BigDecimal change = cur.getValue().subtract(base.getValue());
            BigDecimal pct = change.divide(base.getValue(), MathContext.DECIMAL128)
                    .multiply(BigDecimal.valueOf(100)).setScale(2, RoundingMode.HALF_UP);
            Trend trend = base.getKey().equals(cur.getKey()) ? Trend.NEW
                    : change.signum() < 0 ? Trend.DOWN : change.signum() > 0 ? Trend.UP : Trend.SAME;
            out.add(new PriceComparison(row.id(), row.shop(), row.name(), row.url(),
                    cur.getValue(), cur.getKey(), base.getValue(), base.getKey(),
                    min, max, avg, change, pct, trend, window.size()));
        }
        return out;
    }

    @Override
    public List<PricePoint> history(long laptopId, int days, LocalDate asOf) {
        List<PricePoint> out = new ArrayList<>();
        snapshots.getOrDefault(laptopId, new TreeMap<>())
                .subMap(asOf.minusDays(days), true, asOf, true)
                .forEach((d, p) -> out.add(new PricePoint(d, p)));
        return out;
    }

    @Override
    public List<PriceEvent> recentEvents(int limit) {
        List<PriceEvent> reversed = new ArrayList<>(eventLog);
        java.util.Collections.reverse(reversed);
        return reversed.stream().limit(limit).toList();
    }

    /** Помощен метод за тестове. */
    public int laptopCount() {
        return byUrl.size();
    }

    public static PriceEvent event(EventType type, long laptopId, LocalDate date, String old, String price) {
        return new PriceEvent(type, laptopId, "ardes", "Тест", "https://x/" + laptopId,
                old == null ? null : new BigDecimal(old), new BigDecimal(price), false, date);
    }
}

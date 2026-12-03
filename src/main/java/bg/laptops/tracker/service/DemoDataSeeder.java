package bg.laptops.tracker.service;

import bg.laptops.tracker.model.EventType;
import bg.laptops.tracker.model.PriceEvent;
import bg.laptops.tracker.model.ScrapedLaptop;
import bg.laptops.tracker.model.StoredLaptop;
import bg.laptops.tracker.repository.PriceRepository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.SplittableRandom;

/**
 * Попълва базата с ДЕМО данни: няколко примерни лаптопа с генерирана 7-дневна история на цените,
 * за да може седмичното сравнение да се покаже веднага, без да се чака седмица реално събиране.
 * Демо лаптопите са маркирани с "[DEMO]" в името и адрес demo.local, така че не се бъркат с реалните.
 */
public class DemoDataSeeder {

    public static final String DEMO_PREFIX = "[DEMO] ";

    private record Template(String shop, String name, int basePrice) {
    }

    private static final List<Template> TEMPLATES = List.of(
            new Template("ardes", "Lenovo ThinkPad E14 Gen 5 14\" 16GB 512GB SSD", 849),
            new Template("ardes", "ASUS Vivobook 14 X1404 14\" 16GB 1TB SSD", 699),
            new Template("technomarket", "HP ProBook 440 G10 14\" 16GB 512GB SSD", 789),
            new Template("technomarket", "Acer Swift X 14 SFX14-71G 14\" 16GB 1TB SSD", 1099),
            new Template("technopolis", "Dell Latitude 3450 14\" 16GB 512GB SSD", 929),
            new Template("technopolis", "Lenovo IdeaPad Slim 5 14\" 16GB 512GB SSD", 749),
            new Template("ozone", "MSI Modern 14 C13M 14\" 16GB 512GB SSD", 649),
            new Template("ozone", "Apple MacBook Air 14.2\" M3 16GB 512GB SSD", 1199),
            new Template("pic", "Gigabyte AERO 14 OLED 14\" 32GB 1TB SSD", 1149),
            new Template("pic", "HP EliteBook 640 G10 14\" 16GB 512GB SSD", 989),
            new Template("laptopbg", "ASUS ExpertBook B1 14\" 16GB 512GB SSD", 719),
            new Template("laptopbg", "Lenovo ThinkBook 14 G6 14\" 16GB 512GB SSD", 679));

    private static final double UNCHANGED_DAY_PROBABILITY = 0.35;
    private static final double STEP_BIAS = 0.42;          // леко по-често цените са били по-високи в миналото
    private static final double STEP_SIZE = 0.06;
    private static final BigDecimal CENTS_DISCOUNT = new BigDecimal("0.01");   // цени от вида 849.99
    private static final long SEED_MULTIPLIER = 0x9E3779B97F4A7C15L;            // разпръсква съседните начални стойности
    private static final long SEED_OFFSET = 42;

    private final PriceRepository repository;
    private final Clock clock;
    private final int days;

    public DemoDataSeeder(PriceRepository repository, Clock clock, int days) {
        this.repository = repository;
        this.clock = clock;
        this.days = days;
    }

    /** Връща броя на демо лаптопите, на които е попълнена история. */
    public int seed() {
        LocalDate today = LocalDate.now(clock);
        int index = 0;
        for (Template t : TEMPLATES) {
            ScrapedLaptop laptop = new ScrapedLaptop(t.shop(), "https://demo.local/" + t.shop() + "/" + index,
                    DEMO_PREFIX + t.name(), BigDecimal.valueOf(t.basePrice()).setScale(2));
            StoredLaptop stored = repository.upsertLaptop(laptop, today);
            backfill(stored, t.basePrice(), today, new SplittableRandom(index * SEED_MULTIPLIER + SEED_OFFSET));
            index++;
        }
        return TEMPLATES.size();
    }

    /**
     * Генерира цена за всеки ден, като тръгва от днешната (базова) цена и се връща назад във времето:
     * в 35% от дните цената не се мени, иначе се променя с до около +-3%.
     */
    private void backfill(StoredLaptop stored, int basePrice, LocalDate today, SplittableRandom rnd) {
        double[] prices = new double[days + 1];          // prices[0] = днес, prices[k] = преди k дни
        prices[0] = basePrice;
        for (int k = 1; k <= days; k++) {
            boolean unchanged = rnd.nextDouble() < UNCHANGED_DAY_PROBABILITY;
            double step = (rnd.nextDouble() - STEP_BIAS) * STEP_SIZE;
            prices[k] = unchanged ? prices[k - 1] : prices[k - 1] * (1 + step);
        }
        BigDecimal previous = null;
        for (int ago = days; ago >= 0; ago--) {
            BigDecimal value = BigDecimal.valueOf(Math.round(prices[ago])).setScale(2)
                    .subtract(CENTS_DISCOUNT);
            LocalDate date = today.minusDays(ago);
            repository.saveSnapshotIfAbsent(stored.id(), date, value);
            if (ago == 0 && previous != null && previous.compareTo(value) != 0) {
                EventType type = value.compareTo(previous) < 0 ? EventType.DROP : EventType.RISE;
                repository.saveEvent(new PriceEvent(type, stored.id(), stored.shopCode(),
                        stored.name(), stored.url(), previous, value, false, today));
            }
            previous = value;
        }
    }
}

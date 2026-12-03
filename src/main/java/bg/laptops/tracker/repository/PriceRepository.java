package bg.laptops.tracker.repository;

import bg.laptops.tracker.model.PriceComparison;
import bg.laptops.tracker.model.PriceEvent;
import bg.laptops.tracker.model.PricePoint;
import bg.laptops.tracker.model.ScrapedLaptop;
import bg.laptops.tracker.model.StoredLaptop;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Достъп до данните. Бизнес логиката зависи само от този интерфейс, а не от конкретна база данни
 * (Dependency Inversion). Имплементации: {@link JdbcPriceRepository} (PostgreSQL) и
 * in-memory версия за тестове.
 */
public interface PriceRepository {

    /** Добавя лаптопа, ако го няма, иначе обновява името и датата на последно виждане. */
    StoredLaptop upsertLaptop(ScrapedLaptop laptop, LocalDate seenOn);

    /** Последната записана цена СТРОГО преди дадена дата. */
    Optional<BigDecimal> findPriceBefore(long laptopId, LocalDate date);

    /** Най-ниската записана цена за лаптопа. */
    Optional<BigDecimal> findLowestPrice(long laptopId);

    /** Записва (или презаписва) дневната снимка на цената. */
    void saveSnapshot(long laptopId, LocalDate date, BigDecimal price);

    /** Записва снимка само ако за тази дата няма такава. Връща true, ако е записана. */
    boolean saveSnapshotIfAbsent(long laptopId, LocalDate date, BigDecimal price);

    /** Записва събитие. Връща true, ако е ново или цената му се е променила (т.е. трябва да се известява). */
    boolean saveEvent(PriceEvent event);

    /** Сравнение на текущата цена с цената отпреди {@code days} дни за всички лаптопи в продажба. */
    List<PriceComparison> compare(int days, LocalDate asOf);

    /** Дневна история на цената за последните {@code days} дни. */
    List<PricePoint> history(long laptopId, int days, LocalDate asOf);

    /** Последните събития (най-новите първи). */
    List<PriceEvent> recentEvents(int limit);
}

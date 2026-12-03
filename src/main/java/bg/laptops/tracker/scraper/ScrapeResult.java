package bg.laptops.tracker.scraper;

import bg.laptops.tracker.model.ScrapedLaptop;

import java.util.List;

/** Резултат от обхождането на един магазин: подходящи лаптопи + статистика. */
public record ScrapeResult(String shopCode, List<ScrapedLaptop> laptops, Stats stats) {

    /** Броячи за диагностика (колко карти са отпаднали и защо). */
    public record Stats(int cards, int noPrice, int priceOut, int specMismatch, int unknown) {
    }
}

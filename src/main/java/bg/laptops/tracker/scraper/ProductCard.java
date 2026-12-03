package bg.laptops.tracker.scraper;

/** Продуктова "карта" от списък: адрес, име и целият текст около линка (съдържа цена и характеристики). */
public record ProductCard(String url, String name, String text) {
}

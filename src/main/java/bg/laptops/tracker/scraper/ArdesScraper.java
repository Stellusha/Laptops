package bg.laptops.tracker.scraper;

import bg.laptops.tracker.config.ShopDefinition;

/**
 * Ardes слага рекламни надписи пред името ("купи без лихва топ продукт -29% 45 W USB PD Лаптоп ...").
 * Тук ги махаме, като оставяме текста от думата "Лаптоп" нататък.
 */
public class ArdesScraper extends ShopScraper {

    private static final String MARKER = "лаптоп";

    public ArdesScraper(ShopDefinition shop, ScraperContext ctx) {
        super(shop, ctx);
    }

    @Override
    protected String cleanName(String rawName) {
        int idx = rawName.toLowerCase().indexOf(MARKER);
        return idx > 0 ? rawName.substring(idx).trim() : rawName.trim();
    }
}

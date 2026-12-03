package bg.laptops.tracker.scraper;

import bg.laptops.tracker.config.ShopDefinition;

import java.util.List;

/** Създава подходящия скрейпър за всеки магазин (Factory). */
public final class ScraperFactory {

    private ScraperFactory() {
    }

    public static ShopScraper create(ShopDefinition shop, ScraperContext ctx) {
        return switch (shop.code()) {
            case "ardes" -> new ArdesScraper(shop, ctx);
            case "flip" -> new FlipScraper(shop, ctx);
            default -> new GenericShopScraper(shop, ctx);
        };
    }

    public static List<ShopScraper> createAll(List<ShopDefinition> shops, ScraperContext ctx) {
        return shops.stream().map(s -> create(s, ctx)).toList();
    }
}

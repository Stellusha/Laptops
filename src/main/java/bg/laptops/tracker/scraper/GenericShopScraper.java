package bg.laptops.tracker.scraper;

import bg.laptops.tracker.config.ShopDefinition;

/** Стандартен скрейпър, който ползва общия алгоритъм без промени. */
public class GenericShopScraper extends ShopScraper {

    public GenericShopScraper(ShopDefinition shop, ScraperContext ctx) {
        super(shop, ctx);
    }
}

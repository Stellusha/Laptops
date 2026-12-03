package bg.laptops.tracker.scraper;

import bg.laptops.tracker.config.ShopDefinition;

import java.util.regex.Pattern;

/**
 * Flip.bg (реновирани устройства). Целият ред на продукта е един линк, чийто текст съдържа заглавието
 * два пъти, етикети за наличност и "Доставка: ...". Оставяме само заглавието.
 */
public class FlipScraper extends ShopScraper {

    private static final String DELIVERY_MARKER = "Доставка";
    private static final int TITLE_PREFIX_LENGTH = 15;
    private static final Pattern STOCK_LABEL =
            Pattern.compile("\\s*(Последен в наличност|Ограничена наличност)\\s*$");

    public FlipScraper(ShopDefinition shop, ScraperContext ctx) {
        super(shop, ctx);
    }

    @Override
    protected String cleanName(String rawName) {
        String name = rawName;
        int delivery = name.indexOf(DELIVERY_MARKER);
        if (delivery > 0) {
            name = name.substring(0, delivery);
        }
        String titleStart = name.substring(0, Math.min(TITLE_PREFIX_LENGTH, name.length()));
        int repeated = name.indexOf(titleStart, 1);
        if (repeated > 0) {
            name = name.substring(0, repeated);
        }
        return STOCK_LABEL.matcher(name.trim()).replaceAll("");
    }
}

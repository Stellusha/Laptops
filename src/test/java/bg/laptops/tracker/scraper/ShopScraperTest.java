package bg.laptops.tracker.scraper;

import bg.laptops.tracker.config.SearchCriteria;
import bg.laptops.tracker.config.ShopDefinition;
import bg.laptops.tracker.model.ScrapedLaptop;
import bg.laptops.tracker.parser.PriceParser;
import bg.laptops.tracker.parser.SpecParser;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShopScraperTest {

    private static final String START = "https://shop.test/laptops";

    private static String card(String slug, String title, String specs, String price) {
        return "<div class=\"item\"><a href=\"/product/" + slug + "\">" + title + "</a><p>" + specs
                + "</p><b>" + price + "</b></div>";
    }

    private ScraperContext ctx(FakeFetcher fetcher) {
        SearchCriteria c = SearchCriteria.defaults();
        return new ScraperContext(fetcher, new PriceParser(c), new SpecParser(c), SpecCache.inMemory(), c);
    }

    private ShopDefinition shop(boolean deep) {
        return new ShopDefinition("test", "Test", START, "/product/", 5, deep);
    }

    @Test
    void crawlsPagesAndKeepsOnlyMatchingLaptops() {
        FakeFetcher fetcher = new FakeFetcher()
                .page(START, "<html><head><link rel=\"next\" href=\"/laptops?page=2\"></head><body>"
                        + card("good", "Lenovo Good", "14\" 16GB 512GB SSD", "899.00 €")
                        + card("small-ssd", "HP Small", "14\" 16GB 256GB SSD", "699.00 €")
                        + card("big-screen", "Acer Big", "15.6\" 16GB 512GB SSD", "749.00 €")
                        + card("pricey", "Dell Pricey", "14\" 32GB 1TB SSD", "2 499.00 €")
                        + "</body></html>")
                .page("https://shop.test/laptops?page=2", "<html><body>"
                        + card("good2", "ASUS Good2", "14\" 16GB 1TB SSD", "1 955,83 лв.")
                        + "</body></html>");

        ScrapeResult result = new GenericShopScraper(shop(false), ctx(fetcher)).scrape();

        List<String> names = result.laptops().stream().map(ScrapedLaptop::name).toList();
        assertEquals(List.of("Lenovo Good", "ASUS Good2"), names);
        assertEquals(new BigDecimal("1000.00"), result.laptops().get(1).price(), "лева -> евро");
        assertEquals(5, result.stats().cards());
        assertEquals(1, result.stats().priceOut());
        assertEquals(2, result.stats().specMismatch());
    }

    @Test
    void readsMissingSpecsFromProductPageAndCachesThem() {
        FakeFetcher fetcher = new FakeFetcher()
                .page(START, "<html><body>" + card("p1", "Lenovo Mystery", "14\" лаптоп", "799.00 €") + "</body></html>")
                .page("https://shop.test/product/p1",
                        "<html><head><meta name=\"description\" content=\"16GB RAM, 512GB SSD\"></head><body><h1>Lenovo</h1></body></html>");
        ScraperContext ctx = ctx(fetcher);

        ScrapeResult first = new GenericShopScraper(shop(true), ctx).scrape();
        assertEquals(1, first.laptops().size());
        var cached = ctx.cache().get("https://shop.test/product/p1").orElseThrow();
        assertEquals(bg.laptops.tracker.model.Match.YES, cached.ram());
        assertEquals(bg.laptops.tracker.model.Match.YES, cached.ssd());

        long productPageRequests = fetcher.requested.stream().filter(u -> u.endsWith("/product/p1")).count();
        new GenericShopScraper(shop(true), ctx).scrape();
        assertEquals(productPageRequests, fetcher.requested.stream().filter(u -> u.endsWith("/product/p1")).count(),
                "втори път страницата на продукта не се отваря - ползва се кешът");
    }

    @Test
    void unknownSpecsWithoutDeepFetchAreSkipped() {
        FakeFetcher fetcher = new FakeFetcher()
                .page(START, "<html><body>" + card("p1", "Lenovo Mystery", "14\" лаптоп", "799.00 €") + "</body></html>");
        ScrapeResult result = new GenericShopScraper(shop(false), ctx(fetcher)).scrape();
        assertTrue(result.laptops().isEmpty());
        assertEquals(1, result.stats().unknown());
    }

    @Test
    void returnsEmptyResultWhenShopIsUnreachable() {
        ScrapeResult result = new GenericShopScraper(shop(false), ctx(new FakeFetcher())).scrape();
        assertTrue(result.laptops().isEmpty());
    }

    @Test
    void ardesScraperStripsPromoTextFromName() {
        FakeFetcher fetcher = new FakeFetcher().page(START, "<html><body>"
                + card("a1", "купи без лихва топ продукт -29% 45 W USB PD Лаптоп HP ProBook 4 G1iR 14",
                "14\" 16GB 512GB SSD", "849.99 €") + "</body></html>");
        ScrapeResult result = ScraperFactory.create(
                new ShopDefinition("ardes", "Ardes", START, "/product/", 5, false), ctx(fetcher)).scrape();
        assertEquals("Лаптоп HP ProBook 4 G1iR 14", result.laptops().get(0).name());
    }

    @Test
    void respectsMaxPagesLimit() {
        FakeFetcher fetcher = new FakeFetcher()
                .page(START, "<html><head><link rel=\"next\" href=\"/laptops?page=2\"></head><body>"
                        + card("a", "Lenovo A", "14\" 16GB 512GB SSD", "899.00 €") + "</body></html>")
                .page("https://shop.test/laptops?page=2", "<html><body>"
                        + card("b", "Lenovo B", "14\" 16GB 512GB SSD", "899.00 €") + "</body></html>");
        ShopDefinition onePage = new ShopDefinition("test", "Test", START, "/product/", 1, false);
        assertEquals(1, new GenericShopScraper(onePage, ctx(fetcher)).scrape().laptops().size());
    }

    @Test
    void sameProductOnTwoPagesIsCountedOnce() {
        String duplicate = card("same", "Lenovo Same", "14\" 16GB 512GB SSD", "899.00 €");
        FakeFetcher fetcher = new FakeFetcher()
                .page(START, "<html><head><link rel=\"next\" href=\"/laptops?page=2\"></head><body>" + duplicate + "</body></html>")
                .page("https://shop.test/laptops?page=2", "<html><body>" + duplicate + "</body></html>");
        assertEquals(1, new GenericShopScraper(shop(false), ctx(fetcher)).scrape().laptops().size());
    }

    @Test
    void productWithoutPriceIsCountedButNotReturned() {
        FakeFetcher fetcher = new FakeFetcher().page(START, "<html><body>"
                + "<div><a href=\"/product/x\">Lenovo X</a><p>14\" 16GB 512GB SSD</p></div></body></html>");
        ScrapeResult result = new GenericShopScraper(shop(false), ctx(fetcher)).scrape();
        assertTrue(result.laptops().isEmpty());
    }
}

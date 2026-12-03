package bg.laptops.tracker.scraper;

import bg.laptops.tracker.config.SearchCriteria;
import bg.laptops.tracker.config.ShopCatalog;
import bg.laptops.tracker.config.ShopDefinition;
import bg.laptops.tracker.model.ScrapedLaptop;
import bg.laptops.tracker.parser.PriceParser;
import bg.laptops.tracker.parser.SpecParser;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Структурата на страницата е взета от реалната https://flip.bg/laptop/ (проверена на 2 декември 2026):
 * целият ред на продукта е линк, цената е "599<sup>99</sup> €", заглавието се повтаря два пъти.
 */
class FlipShopTest {

    private static String productLink(String slug, String title1, String title2, String euros, String cents) {
        return "<a href=\"/bg/magazin/apple/" + slug + "/75268712/?%D1%81%D1%8A%D1%81%D1%82%D0%BE%D1%8F%D0%BD%D0%B8%D0%B5=x\">"
                + "<span>" + title1 + "</span><span>" + title2 + "</span><span>Последен в наличност</span>"
                + "<span>" + title1 + "</span><span>" + title2 + "</span>"
                + "<span>Доставка: приблизително 2-3 работни дни</span><span>Вноски с <b>0% лихва</b></span>"
                + "<span>" + euros + "<sup>" + cents + "</sup> €</span><button>Добави в количката</button></a>";
    }

    private static final String PAGE = "<html><body><div class=\"grid\">"
            + productLink("laptopi-apple-macbook-pro-14-2023-m2-pro", "Apple MacBook Pro 14″ 2023, M2 Pro 10 Cores, 16 GB, 16 core GPU",
            "512 GB, Space Gray, Много добро", "999", "99")
            + productLink("laptopi-apple-macbook-air-13-2020-m1", "Apple MacBook Air 13″ 2020, M1 8 Cores, 8 GB, 8 core GPU",
            "256 GB, Gold, Отлично", "449", "99")
            + productLink("laptopi-apple-macbook-pro-14-2021-m1-pro", "Apple MacBook Pro 14″ 2021, M1 Pro 8 Cores, 16 GB, 14 core GPU",
            "1 TB, Silver, Като нов", "1 499", "99")
            // реален случай от flip.bg: "...Graphics 655" и "512 GB" са съседни елементи -> без интервал стават "655512 GB"
            + productLink("laptopi-apple-macbook-pro-14-2019-i7", "Apple MacBook Pro 14″ 2019, i7 2.6 GHz, 16 GB, Intel Iris Plus Graphics 655",
            "512 GB, Silver, Отлично", "849", "99")
            + "</div></body></html>";

    private List<ScrapedLaptop> scrape(String html) {
        SearchCriteria criteria = SearchCriteria.defaults();
        FakeFetcher fetcher = new FakeFetcher().page("https://flip.bg/laptop/", html);
        ScraperContext ctx = new ScraperContext(fetcher, new PriceParser(criteria), new SpecParser(criteria),
                SpecCache.inMemory(), criteria);
        ShopDefinition flip = ShopCatalog.defaults().stream().filter(s -> s.code().equals("flip")).findFirst().orElseThrow();
        return ScraperFactory.create(flip, ctx).scrape().laptops();
    }

    @Test
    void readsSuperscriptPricesAndKeepsOnlyMatchingLaptops() {
        List<ScrapedLaptop> found = scrape(PAGE);

        assertEquals(2, found.size(), "13″ е с грешен екран, а 2021 е над бюджета (1499.99 €)");
        ScrapedLaptop laptop = found.get(0);
        assertEquals(new BigDecimal("999.99"), laptop.price(), "599<sup>99</sup> трябва да е 599.99, а не 59999");
        assertTrue(laptop.url().endsWith("/laptopi-apple-macbook-pro-14-2023-m2-pro/75268712/"));
    }

    @Test
    void adjacentElementsDoNotMergeIntoOneNumber() {
        List<ScrapedLaptop> found = scrape(PAGE);
        assertTrue(found.stream().anyMatch(l -> l.url().contains("macbook-pro-14-2019-i7")),
                "\"Graphics 655\" + \"512 GB\" не трябва да стане \"655512 GB\"");
        assertEquals(new BigDecimal("849.99"), found.get(1).price());
    }

    @Test
    void nameContainsTitleOnlyOnce() {
        String name = scrape(PAGE).get(0).name();
        assertTrue(name.startsWith("Apple MacBook Pro 14″ 2023"));
        assertEquals(1, name.split("Apple MacBook", -1).length - 1, "заглавието не трябва да се повтаря: " + name);
        assertFalse(name.contains("Доставка"));
        assertFalse(name.contains("Последен в наличност"));
    }
}

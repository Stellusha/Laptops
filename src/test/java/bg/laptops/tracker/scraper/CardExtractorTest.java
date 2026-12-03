package bg.laptops.tracker.scraper;

import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CardExtractorTest {

    private static final String HTML = """
            <html><body>
              <div class="list">
                <div class="item"><a href="/product/lenovo-1"><h3>Lenovo ThinkPad E14</h3></a>
                  <p>14" 16GB 512GB SSD</p><span class="old">1 099.00 €</span><span>899.00 €</span></div>
                <div class="item"><a href="/product/hp-2?ref=list#top" title="HP ProBook 440"><img alt="HP"></a>
                  <p>14" 8GB 256GB SSD</p><span>615.99 €</span></div>
                <div class="item"><a href="/product/no-price-3">Без цена</a></div>
                <a href="/about">За нас</a>
              </div>
              <script>var x = "/product/ghost-9 100 €";</script>
            </body></html>""";

    @Test
    void findsEachProductCardWithItsOwnTextAndName() {
        CardExtractor extractor = new CardExtractor(Pattern.compile("/product/"));
        List<ProductCard> cards = extractor.extract(Jsoup.parse(HTML, "https://shop.test/laptops"), "https://shop.test/laptops");

        assertEquals(2, cards.size(), "картата без цена и линкът /about не са продукти");
        ProductCard first = cards.get(0);
        assertEquals("https://shop.test/product/lenovo-1", first.url());
        assertEquals("Lenovo ThinkPad E14", first.name());
        assertTrue(first.text().contains("899.00 €") && first.text().contains("512GB"));
        assertTrue(!first.text().contains("HP ProBook"), "картите не трябва да се смесват");

        ProductCard second = cards.get(1);
        assertEquals("https://shop.test/product/hp-2", second.url(), "параметрите и котвата се махат");
        assertEquals("HP ProBook 440", second.name());
    }

    @Test
    void paginationFindsRelNextAndNumberedLinks() {
        var doc = Jsoup.parse("<html><head><link rel=\"next\" href=\"/laptops?page=2\"></head><body></body></html>",
                "https://shop.test/laptops");
        assertEquals("https://shop.test/laptops?page=2",
                PageNavigator.candidates(doc, "https://shop.test/laptops", "https://shop.test/laptops", 1).get(0));

        var numbered = Jsoup.parse("<div class=\"pagination\"><a href=\"/l?p=1\">1</a><a href=\"/l?p=2\">2</a></div>",
                "https://shop.test/l");
        assertEquals("https://shop.test/l?p=2",
                PageNavigator.candidates(numbered, "https://shop.test/l", "https://shop.test/l", 1).get(0));

        var none = PageNavigator.candidates(Jsoup.parse("<body></body>", "https://s.t/x"), "https://s.t/x", "https://s.t/x", 2);
        assertEquals(List.of("https://s.t/x?page=3", "https://s.t/x?page=2"), none);
    }
}

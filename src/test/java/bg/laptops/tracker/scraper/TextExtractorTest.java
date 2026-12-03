package bg.laptops.tracker.scraper;

import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextExtractorTest {

    @Test
    void adjacentElementsAreSeparatedBySpace() {
        var doc = Jsoup.parse("<p><span>Graphics 655</span><span>512 GB</span></p>");
        assertEquals("Graphics 655 512 GB", TextExtractor.spaced(doc.body()));
        assertTrue(doc.body().text().contains("655512"), "Jsoup.text() слепва - затова ползваме TextExtractor");
    }

    @Test
    void superscriptCentsBecomeDecimalPart() {
        var doc = Jsoup.parse("<div><span>599<sup>99</sup> €</span></div>");
        TextExtractor.inlineSuperscriptCents(doc.body());
        assertEquals("599 .99 €", TextExtractor.spaced(doc.body()));
    }

    @Test
    void superscriptCentsAfterElementAreAlsoHandled() {
        var doc = Jsoup.parse("<div><b>1 299</b><sup>00</sup> €</div>");
        TextExtractor.inlineSuperscriptCents(doc.body());
        assertTrue(PriceTexts.fix(TextExtractor.spaced(doc.body())).contains("299.00"));
    }

    @Test
    void superscriptThatIsNotCentsIsLeftAlone() {
        var doc = Jsoup.parse("<p>Цена<sup>12</sup> без бележка, M<sup>2</sup>, 5<sup>®</sup></p>");
        TextExtractor.inlineSuperscriptCents(doc.body());
        assertTrue(doc.body().html().contains("<sup>12</sup>"), "индекс, който не следва число, не се пипа");
        assertTrue(doc.body().html().contains("<sup>2</sup>"));
        assertTrue(doc.body().html().contains("<sup>®</sup>"));
    }

    /** Малък помощник, за да се използва реалната функция за слепване на стотинки. */
    private static final class PriceTexts {
        static String fix(String text) {
            return bg.laptops.tracker.parser.PriceParser.fixText(text);
        }
    }
}

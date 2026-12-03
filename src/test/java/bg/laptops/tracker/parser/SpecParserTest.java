package bg.laptops.tracker.parser;

import bg.laptops.tracker.config.SearchCriteria;
import bg.laptops.tracker.model.Match;
import bg.laptops.tracker.model.Specs;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpecParserTest {

    private final SpecParser parser = new SpecParser(SearchCriteria.defaults());

    @Test
    void screenSize() {
        assertEquals(Match.YES, parser.screen("Лаптоп 14\" FHD"));
        assertEquals(Match.YES, parser.screen("MacBook Air 14.2″"));
        assertEquals(Match.YES, parser.screen("Размер на екрана: 14.0"));
        assertEquals(Match.NO, parser.screen("Лаптоп 15.6\" FHD"));
        assertEquals(Match.UNKNOWN, parser.screen("Лаптоп без размер"));
    }

    @Test
    void ram() {
        assertEquals(Match.YES, parser.ram("16GB DDR5"));
        assertEquals(Match.YES, parser.ram("32 GB RAM"));
        assertEquals(Match.NO, parser.ram("8GB DDR4"));
        assertEquals(Match.UNKNOWN, parser.ram("без памет"));
    }

    @Test
    void ssd() {
        assertEquals(Match.YES, parser.ssd("512GB SSD"));
        assertEquals(Match.YES, parser.ssd("SSD 1TB NVMe"));
        assertEquals(Match.NO, parser.ssd("256GB SSD"));
        assertEquals(Match.YES, parser.ssd("16GB/512GB"));
        assertEquals(Match.YES, parser.ssd("SSD (GB): 512"));
        assertEquals(Match.UNKNOWN, parser.ssd("Intel Core i5"));
    }

    @Test
    void wholeProductText() {
        Specs ok = parser.parse("Lenovo ThinkPad 14\" 16GB 512GB SSD");
        assertTrue(ok.allMatch());
        Specs bad = parser.parse("Lenovo 15.6\" 16GB 512GB SSD");
        assertTrue(bad.anyMismatch());
        Specs partial = parser.parse("Lenovo 14\" 16GB");
        assertTrue(partial.hasUnknown());
        assertEquals(Match.UNKNOWN, partial.ssd());
    }

    @Test
    void specsCodecAndMerge() {
        Specs s = new Specs(Match.YES, Match.NO, Match.UNKNOWN);
        assertEquals("YNU", s.encode());
        assertEquals(s, Specs.decode("YNU"));
        assertEquals(Specs.UNKNOWN, Specs.decode("bad"));
        Specs merged = s.fillUnknownFrom(new Specs(Match.NO, Match.YES, Match.YES));
        assertEquals(new Specs(Match.YES, Match.NO, Match.YES), merged);
    }

    @Test
    void emptyTextIsUnknownEverywhere() {
        assertEquals(Specs.UNKNOWN, parser.parse(""));
    }

    @Test
    void ignoresImplausibleScreenSizes() {
        assertEquals(Match.UNKNOWN, parser.screen("Монитор 55\" 4K"));
    }

    @Test
    void screenSizeJustOutsideRangeIsRejected() {
        assertEquals(Match.NO, parser.screen("Лаптоп 15\""));
        assertEquals(Match.NO, parser.screen("Лаптоп 13.3\""));
    }
}

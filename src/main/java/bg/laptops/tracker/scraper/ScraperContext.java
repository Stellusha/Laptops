package bg.laptops.tracker.scraper;

import bg.laptops.tracker.config.SearchCriteria;
import bg.laptops.tracker.parser.PriceParser;
import bg.laptops.tracker.parser.SpecParser;

/** Споделените зависимости на всички скрейпъри (внедряват се през конструктора). */
public record ScraperContext(HtmlFetcher fetcher, PriceParser prices, SpecParser specs,
                             SpecCache cache, SearchCriteria criteria) {
}

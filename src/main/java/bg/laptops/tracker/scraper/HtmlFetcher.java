package bg.laptops.tracker.scraper;

import org.jsoup.nodes.Document;

import java.util.Optional;

/** Зарежда HTML страница. Интерфейс, за да може в тестовете да се подмени с фалшива имплементация. */
public interface HtmlFetcher {

    /** Връща разчетената страница или празен резултат при грешка / HTTP код различен от 200. */
    Optional<Document> fetch(String url);
}

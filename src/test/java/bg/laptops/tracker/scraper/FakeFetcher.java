package bg.laptops.tracker.scraper;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Фалшив HtmlFetcher за тестове: връща предварително зададен HTML по адрес, без мрежа. */
public class FakeFetcher implements HtmlFetcher {
    private final Map<String, String> pages = new HashMap<>();
    public final List<String> requested = new ArrayList<>();

    public FakeFetcher page(String url, String html) {
        pages.put(url, html);
        return this;
    }

    @Override
    public Optional<Document> fetch(String url) {
        requested.add(url);
        String html = pages.get(url);
        return html == null ? Optional.empty() : Optional.of(Jsoup.parse(html, url));
    }
}

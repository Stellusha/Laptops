package bg.laptops.tracker.scraper;

import bg.laptops.tracker.model.Specs;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Допълва неизвестните характеристики от страницата на самия продукт.
 * Резултатът се пази в {@link SpecCache}, за да не се отваря една и съща страница всеки ден.
 */
class ProductPageSpecReader {

    private static final int MAX_BODY_CHARS = 3000;
    private static final Pattern JSON_LD_FIELD =
            Pattern.compile("\"(?:name|description)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");

    private final ScraperContext ctx;

    ProductPageSpecReader(ScraperContext ctx) {
        this.ctx = ctx;
    }

    /** Връща характеристиките от картата, допълнени (където са неизвестни) от страницата на продукта. */
    Specs complete(String productUrl, Specs fromCard) {
        Optional<Specs> cached = ctx.cache().get(productUrl);
        if (cached.isPresent()) {
            return fromCard.fillUnknownFrom(cached.get());
        }
        String text = readPageText(productUrl);
        if (text.isEmpty()) {
            return fromCard;                      // неуспешно зареждане - не се запомня, ще опитаме пак
        }
        Specs fromPage = ctx.specs().parse(text);
        ctx.cache().put(productUrl, fromPage);
        return fromCard.fillUnknownFrom(fromPage);
    }

    private String readPageText(String url) {
        Optional<Document> loaded = ctx.fetcher().fetch(url);
        if (loaded.isEmpty()) {
            return "";
        }
        Document page = loaded.get();
        List<String> parts = new ArrayList<>(structuredData(page));
        boolean hasStructuredData = !parts.isEmpty();
        addIfPresent(parts, page.selectFirst("meta[name=description]"), true);
        addIfPresent(parts, page.selectFirst("h1"), false);
        if (!hasStructuredData) {                 // няма JSON-LD - добавяме и началото на страницата
            parts.add(bodyStart(page));
        }
        return String.join(" ", parts).trim();
    }

    private static List<String> structuredData(Document page) {
        List<String> found = new ArrayList<>();
        for (Element script : page.select("script[type=application/ld+json]")) {
            Matcher m = JSON_LD_FIELD.matcher(script.data());
            while (m.find()) {
                found.add(m.group(1).replace("\\\"", "\"").replace("\\n", " "));
            }
        }
        return found;
    }

    private static void addIfPresent(List<String> parts, Element element, boolean useContentAttribute) {
        if (element == null) {
            return;
        }
        String value = useContentAttribute ? element.attr("content") : element.text();
        if (!value.isBlank()) {
            parts.add(value);
        }
    }

    private static String bodyStart(Document page) {
        page.select("script, style, noscript").remove();
        String body = TextExtractor.spaced(page);
        return body.length() > MAX_BODY_CHARS ? body.substring(0, MAX_BODY_CHARS) : body;
    }
}

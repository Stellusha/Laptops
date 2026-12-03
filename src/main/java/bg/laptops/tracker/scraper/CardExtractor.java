package bg.laptops.tracker.scraper;

import bg.laptops.tracker.parser.PriceParser;
import bg.laptops.tracker.util.UrlUtils;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Намира продуктовите карти в страница БЕЗ CSS селектори на конкретен магазин:
 * за всеки линк към продукт се качва нагоре по дървото до най-малкия блок, който съдържа цена
 * и не обхваща други продукти.
 */
public class CardExtractor {

    private static final Set<String> STOP_TAGS = Set.of("body", "html", "#root");
    private static final Pattern HAS_PRICE = Pattern.compile("\\d\\s*(€|EUR\\b|евро|лв\\.?|лева|BGN\\b)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS);

    private static final int MAX_NAME_LENGTH = 200;

    private final Pattern linkPattern;

    public CardExtractor(Pattern linkPattern) {
        this.linkPattern = linkPattern;
    }

    public List<ProductCard> extract(Document page, String baseUrl) {
        Document work = page.clone();
        work.select("script, style, noscript, template").remove();
        TextExtractor.inlineSuperscriptCents(work);

        Map<String, ProductCard> cards = new LinkedHashMap<>();
        for (Element a : work.select("a[href]")) {
            String href = a.attr("href");
            if (!linkPattern.matcher(href).find()) {
                continue;
            }
            String url = UrlUtils.resolveClean(baseUrl, href).orElse(null);
            if (url == null || cards.containsKey(url)) {
                continue;
            }
            Element block = findCardBlock(a, baseUrl);
            if (block == null) {
                continue;
            }
            cards.put(url, new ProductCard(url, bestName(block, url, baseUrl), normalize(TextExtractor.spaced(block))));
        }
        return new ArrayList<>(cards.values());
    }

    /**
     * Най-малкият блок около линка (включително самият линк), който съдържа цена.
     * Връща null, ако преди това блокът обхване линкове към няколко различни продукта.
     */
    private Element findCardBlock(Element link, String baseUrl) {
        Element node = link;
        while (true) {
            if (productHrefs(node, baseUrl).size() > 1) {
                return null;
            }
            if (HAS_PRICE.matcher(PriceParser.fixText(TextExtractor.spaced(node))).find()) {
                return node;
            }
            Element parent = node.parent();
            if (parent == null || STOP_TAGS.contains(parent.tagName())) {
                return null;
            }
            node = parent;
        }
    }

    private Set<String> productHrefs(Element node, String baseUrl) {
        Set<String> hrefs = new java.util.HashSet<>();
        for (Element x : node.select("a[href]")) {
            if (linkPattern.matcher(x.attr("href")).find()) {
                UrlUtils.resolveClean(baseUrl, x.attr("href")).ifPresent(hrefs::add);
            }
        }
        return hrefs;
    }

    private String bestName(Element block, String url, String baseUrl) {
        List<String> names = new ArrayList<>();
        for (Element x : block.select("a[href]")) {
            if (UrlUtils.resolveClean(baseUrl, x.attr("href")).filter(url::equals).isPresent()) {
                names.add(normalize(x.text()));
                names.add(x.attr("title"));
            }
        }
        for (Element img : block.select("img")) {
            names.add(img.attr("alt"));
        }
        for (Element h : block.select("h2, h3, h4")) {
            names.add(normalize(h.text()));
        }
        String name = names.stream().filter(n -> n != null && !n.isBlank())
                .max(Comparator.comparingInt(String::length))
                .orElse(url.substring(url.lastIndexOf('/') + 1));
        return name.length() > MAX_NAME_LENGTH ? name.substring(0, MAX_NAME_LENGTH) : name;
    }

    private static String normalize(String s) {
        return s == null ? "" : s.trim().replaceAll("\\s+", " ");
    }
}

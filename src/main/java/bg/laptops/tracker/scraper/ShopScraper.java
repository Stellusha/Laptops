package bg.laptops.tracker.scraper;

import bg.laptops.tracker.config.ShopDefinition;
import bg.laptops.tracker.model.ScrapedLaptop;
import bg.laptops.tracker.model.Specs;
import bg.laptops.tracker.util.Log;
import org.jsoup.nodes.Document;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Базов клас за всички магазини (шаблонен метод).
 * {@link #scrape()} описва общия алгоритъм - обхождане на страниците и филтриране на продуктите.
 * Наследниците променят само отделни стъпки ({@link #cleanName}, {@link #nextPageCandidates}).
 */
public abstract class ShopScraper {

    protected final ShopDefinition shop;
    protected final ScraperContext ctx;
    private final CardExtractor extractor;
    private final ProductPageSpecReader pageReader;

    protected ShopScraper(ShopDefinition shop, ScraperContext ctx) {
        this.shop = shop;
        this.ctx = ctx;
        this.extractor = new CardExtractor(Pattern.compile(shop.linkRegex()));
        this.pageReader = new ProductPageSpecReader(ctx);
    }

    public String code() {
        return shop.code();
    }

    // ---- кукички за наследниците -------------------------------------------------------------

    /** Почиства името на продукта (напр. маха рекламни надписи). По подразбиране не променя нищо. */
    protected String cleanName(String rawName) {
        return rawName;
    }

    /** Адреси, на които може да е следващата страница. */
    protected List<String> nextPageCandidates(Document doc, String currentUrl, int page) {
        return PageNavigator.candidates(doc, currentUrl, shop.startUrl(), page);
    }

    // ---- общ алгоритъм -----------------------------------------------------------------------

    public final ScrapeResult scrape() {
        Crawl crawl = new Crawl(shop.startUrl());
        Optional<Page> current = loadPage(shop.startUrl());
        if (current.map(Page::cards).filter(c -> !c.isEmpty()).isEmpty()) {
            Log.warn("[%s] няма продукти на първата страница - проверете url / linkRegex "
                    + "или магазинът блокира заявките.", shop.code());
            return crawl.result(shop.code());
        }
        int pageNumber = 1;
        while (current.isPresent() && pageNumber <= shop.maxPages()) {
            processPage(current.get(), pageNumber, crawl);
            current = findNextPage(current.get(), pageNumber, crawl);
            pageNumber++;
        }
        ctx.cache().save();
        return crawl.result(shop.code());
    }

    private void processPage(Page page, int pageNumber, Crawl crawl) {
        List<ProductCard> fresh = crawl.takeUnseen(page.cards());
        Log.info("[%s] стр. %d: %d продукта, %d нови", shop.code(), pageNumber, page.cards().size(), fresh.size());
        for (ProductCard card : fresh) {
            crawl.cardsSeen++;
            evaluate(card, crawl);
        }
    }

    /** Решава дали картата е подходящ лаптоп и отчита причината, ако не е. */
    private void evaluate(ProductCard card, Crawl crawl) {
        Optional<BigDecimal> price = ctx.prices().parsePrice(card.text());
        if (price.isEmpty()) {
            crawl.noPrice++;
            return;
        }
        if (price.get().compareTo(ctx.criteria().maxPrice()) > 0) {
            crawl.priceOut++;
            return;
        }
        Specs specs = ctx.specs().parse(card.text());
        if (!specs.anyMismatch() && specs.hasUnknown() && shop.deepFetch()) {
            specs = pageReader.complete(card.url(), specs);
        }
        if (specs.allMatch()) {
            crawl.laptops.add(new ScrapedLaptop(shop.code(), card.url(), cleanName(card.name()), price.get()));
        } else if (specs.anyMismatch()) {
            crawl.specMismatch++;
        } else {
            crawl.unknown++;
        }
    }

    private Optional<Page> findNextPage(Page current, int pageNumber, Crawl crawl) {
        for (String candidate : nextPageCandidates(current.document(), current.url(), pageNumber)) {
            if (!crawl.visited.add(candidate)) {
                continue;
            }
            Optional<Page> page = loadPage(candidate);
            if (page.isPresent() && crawl.hasUnseen(page.get().cards())) {
                return page;
            }
        }
        return Optional.empty();
    }

    private Optional<Page> loadPage(String url) {
        return ctx.fetcher().fetch(url)
                .map(doc -> new Page(doc, url, extractor.extract(doc, url)));
    }

    /** Заредена страница със списък от продукти. */
    private record Page(Document document, String url, List<ProductCard> cards) {
    }

    /** Състояние на едно обхождане: какво е видяно, какво е прието и защо са отпаднали останалите. */
    private static final class Crawl {
        final Set<String> seen = new HashSet<>();
        final Set<String> visited = new HashSet<>();
        final List<ScrapedLaptop> laptops = new ArrayList<>();
        int cardsSeen;
        int noPrice;
        int priceOut;
        int specMismatch;
        int unknown;

        Crawl(String startUrl) {
            visited.add(startUrl);
        }

        List<ProductCard> takeUnseen(List<ProductCard> cards) {
            List<ProductCard> fresh = cards.stream().filter(c -> !seen.contains(c.url())).toList();
            fresh.forEach(c -> seen.add(c.url()));
            return fresh;
        }

        boolean hasUnseen(List<ProductCard> cards) {
            return cards.stream().anyMatch(c -> !seen.contains(c.url()));
        }

        ScrapeResult result(String shopCode) {
            Log.info("[%s] прегледани: %d | подходящи: %d | без цена: %d | над бюджета: %d | не отговарят: %d | неясни: %d",
                    shopCode, cardsSeen, laptops.size(), noPrice, priceOut, specMismatch, unknown);
            return new ScrapeResult(shopCode, laptops,
                    new ScrapeResult.Stats(cardsSeen, noPrice, priceOut, specMismatch, unknown));
        }
    }
}

package bg.laptops.tracker.scraper;

import bg.laptops.tracker.util.UrlUtils;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Намира адреса на следващата страница от списъка (пагинация). */
public final class PageNavigator {

    private static final Set<String> NEXT_LABELS = Set.of("»", "›", ">", ">>", "→", "следваща", "напред", "next");

    private PageNavigator() {
    }

    /** Кандидати за следваща страница: истински линк, после опит с ?page=N+1 и ?page=N. */
    public static List<String> candidates(Document doc, String currentUrl, String startUrl, int pageNo) {
        List<String> out = new ArrayList<>();
        if (doc != null) {
            findNext(doc, currentUrl, pageNo).ifPresent(out::add);
        }
        out.add(UrlUtils.withParam(startUrl, "page", pageNo + 1));
        out.add(UrlUtils.withParam(startUrl, "page", pageNo));
        return out;
    }

    static Optional<String> findNext(Document doc, String base, int pageNo) {
        String current = base.split("#")[0];

        for (Element el : doc.select("link[href], a[href]")) {
            if (hasToken(el.attr("rel"), "next")) {
                Optional<String> url = UrlUtils.resolve(base, el.attr("href"));
                if (url.isPresent()) {
                    return url;
                }
            }
        }
        for (Element a : doc.select("a[href]")) {
            String href = a.attr("href");
            if (href.startsWith("#") || href.startsWith("javascript")) {
                continue;
            }
            String text = a.text().trim().toLowerCase();
            String label = (a.hasAttr("aria-label") ? a.attr("aria-label") : a.attr("title")).toLowerCase();
            if (a.className().toLowerCase().contains("disabled")) {
                continue;
            }
            boolean looksLikeNext = NEXT_LABELS.contains(text)
                    || label.contains("next") || label.contains("следва") || label.contains("напред");
            if (looksLikeNext) {
                Optional<String> u = UrlUtils.resolve(base, href);
                if (u.isPresent() && !u.get().equals(current)) {
                    return u;
                }
            }
            if (text.equals(String.valueOf(pageNo + 1)) && insidePagination(a)) {
                return UrlUtils.resolve(base, href);
            }
        }
        return Optional.empty();
    }

    private static boolean insidePagination(Element a) {
        for (Element p : a.parents()) {
            String meta = (p.className() + " " + p.id()).toLowerCase();
            if (meta.contains("pag")) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasToken(String value, String token) {
        for (String t : value.toLowerCase().split("\\s+")) {
            if (t.equals(token)) {
                return true;
            }
        }
        return false;
    }
}

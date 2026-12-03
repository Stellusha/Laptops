package bg.laptops.tracker.scraper;

import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.NodeTraversor;
import org.jsoup.select.NodeVisitor;

import java.util.regex.Pattern;

/**
 * Извлича текст от HTML така, че съседни елементи да не се слепват.
 * Jsoup {@code text()} слива {@code <span>655</span><span>512 GB</span>} в "655512 GB", а това чупи
 * разпознаването на цени и характеристики; тук всеки текстов възел е отделен с интервал.
 */
public final class TextExtractor {

    private static final Pattern TWO_DIGITS = Pattern.compile("\\d{2}");
    private static final Pattern ENDS_WITH_DIGIT = Pattern.compile(".*\\d\\s*$");

    private TextExtractor() {
    }

    /** Текстът на елемента, като всеки текстов възел е отделен с интервал. */
    public static String spaced(Element element) {
        StringBuilder sb = new StringBuilder();
        NodeTraversor.traverse(new NodeVisitor() {
            @Override
            public void head(Node node, int depth) {
                if (node instanceof TextNode text) {
                    String value = text.text().strip();
                    if (!value.isEmpty()) {
                        sb.append(value).append(' ');
                    }
                }
            }

            @Override
            public void tail(Node node, int depth) {
                // нищо - текстът се събира при влизане във възела
            }
        }, element);
        return sb.toString().trim();
    }

    /**
     * Магазини като Flip.bg пишат цената като {@code 599<sup>99</sup> €}. Заменя горния индекс със
     * ".99", за да се получи 599.99. Променя се само индекс от две цифри, който следва число.
     */
    public static void inlineSuperscriptCents(Element root) {
        for (Element sup : root.select("sup")) {
            String cents = sup.text().trim();
            if (TWO_DIGITS.matcher(cents).matches() && followsNumber(sup)) {
                sup.replaceWith(new TextNode("." + cents));
            }
        }
    }

    private static boolean followsNumber(Element sup) {
        Node previous = sup.previousSibling();
        if (previous == null) {
            return false;
        }
        String text = previous instanceof TextNode t ? t.text() : previous instanceof Element e ? e.text() : "";
        return ENDS_WITH_DIGIT.matcher(text).matches();
    }
}

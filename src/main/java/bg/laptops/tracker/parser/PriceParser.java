package bg.laptops.tracker.parser;

import bg.laptops.tracker.config.SearchCriteria;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Намира цената на продукт в произволен текст. Разпознава евро и лева (лева се превръщат в евро),
 * игнорира вноски, отстъпки и "разлика". Пренесено от функциите to_float / eur_prices / parse_price.
 */
public class PriceParser {

    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
            | Pattern.UNICODE_CHARACTER_CLASS;

    private static final String NUM =
            "(?<![\\d.,])((?:\\d{1,3}(?:[\\s\\u00a0.,]\\d{3})+|\\d+)(?:[.,]\\d{1,2})?)";
    private static final Pattern PRICE =
            Pattern.compile(NUM + "\\s*(€|EUR\\b|евро|лв\\.?|лева|BGN\\b)", FLAGS);
    /** Суми, които НЕ са цена на продукта: вноски, разлики, отстъпки. */
    private static final Pattern NOT_PRICE = Pattern.compile(
            "(?:разлика|от|или за|вноск\\w*|месечно|[-−–])\\s*:?\\s*"
                    + "\\d[\\d\\u00a0.,]*\\s*(?:€|EUR|евро|лв\\.?|лева|BGN)", FLAGS);
    private static final Pattern SPLIT_CENTS = Pattern.compile("(\\d)\\s+([.,]\\d{2})(?!\\d)");

    private final BigDecimal minPrice;
    private final BigDecimal eurRate;

    public PriceParser(SearchCriteria criteria) {
        this.minPrice = criteria.minPrice();
        this.eurRate = criteria.eurRate();
    }

    /** "1 299,99" / "1.299,00" / "1,299.50" -> число. Връща null при неуспех. */
    static Double toNumber(String raw) {
        String s = raw.replace("\u00a0", "").replace(" ", "");
        s = s.replaceAll("^[.,]+|[.,]+$", "");
        if (s.isEmpty()) {
            return null;
        }
        boolean hasComma = s.contains(",");
        boolean hasDot = s.contains(".");
        if (hasComma && hasDot) {
            if (s.lastIndexOf(',') > s.lastIndexOf('.')) {
                s = s.replace(".", "").replace(",", ".");
            } else {
                s = s.replace(",", "");
            }
        } else if (hasComma) {
            int idx = s.lastIndexOf(',');
            String head = s.substring(0, idx);
            String tail = s.substring(idx + 1);
            s = tail.length() <= 2 ? head.replace(",", "") + "." + tail : s.replace(",", "");
        } else if (count(s, '.') > 1 || (count(s, '.') == 1 && s.substring(s.lastIndexOf('.') + 1).length() == 3)) {
            s = s.replace(".", "");
        }
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static int count(String s, char c) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == c) {
                n++;
            }
        }
        return n;
    }

    /** Слепва надписани стотинки: "899 .00 €" -> "899.00 €". */
    public static String fixText(String text) {
        return SPLIT_CENTS.matcher(text).replaceAll("$1$2");
    }

    /** Всички суми в текста, превърнати в евро. */
    public List<BigDecimal> eurPrices(String text) {
        String cleaned = NOT_PRICE.matcher(fixText(text)).replaceAll(" ");
        List<BigDecimal> out = new ArrayList<>();
        Matcher m = PRICE.matcher(cleaned);
        while (m.find()) {
            Double v = toNumber(m.group(1));
            if (v == null) {
                continue;
            }
            BigDecimal value = BigDecimal.valueOf(v);
            String currency = m.group(2).toLowerCase();
            boolean isEuro = currency.startsWith("€") || currency.startsWith("eur") || currency.startsWith("евро");
            if (!isEuro) {
                value = value.divide(eurRate, 2, RoundingMode.HALF_UP);
            }
            out.add(value.setScale(2, RoundingMode.HALF_UP));
        }
        return out;
    }

    /** Текуща цена в евро: най-ниската сума >= минималната (старата цена винаги е по-висока). */
    public Optional<BigDecimal> parsePrice(String text) {
        return eurPrices(text).stream().filter(p -> p.compareTo(minPrice) >= 0).min(BigDecimal::compareTo);
    }
}

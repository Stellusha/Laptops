package bg.laptops.tracker.parser;

import bg.laptops.tracker.config.SearchCriteria;
import bg.laptops.tracker.model.Match;
import bg.laptops.tracker.model.Specs;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Разпознава екран, RAM и SSD в текст и ги сравнява с критериите.
 * За всяка характеристика връща YES / NO / UNKNOWN (UNKNOWN = не се споменава).
 */
public class SpecParser {

    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
            | Pattern.UNICODE_CHARACTER_CLASS;

    private static final Pattern SIZE = Pattern.compile(
            "(?<![\\d.,])(\\d{2}(?:[.,]\\d)?)\\s*(?:\"|''|'|″|”|“|inch\\b|инча|инч\\b)", FLAGS);
    private static final Pattern SIZE_LABEL = Pattern.compile(
            "(?:размер на екрана|display size|screen size|екран)[^0-9]{0,25}(\\d{2}(?:[.,]\\d)?)", FLAGS);
    private static final Pattern GB = Pattern.compile("(?<![\\d.,])(\\d{1,4})\\s?(?:GB|ГБ|GiB)\\b", FLAGS);
    private static final Pattern TB = Pattern.compile("(?<![\\d.,])(\\d(?:[.,]\\d)?)\\s?(?:TB|ТБ)\\b", FLAGS);
    private static final Pattern SSD_ATTR = Pattern.compile("ssd\\s*\\(gb\\)\\W{0,5}(\\d{3,5})", FLAGS);
    private static final Pattern SSD_WORD = Pattern.compile("ssd", Pattern.CASE_INSENSITIVE);

    private static final Set<Integer> RAM_VALUES = Set.of(4, 6, 8, 12, 16, 18, 20, 24, 32, 36, 40, 48, 64, 96);

    private static final double MIN_PLAUSIBLE_INCHES = 10;
    private static final double MAX_PLAUSIBLE_INCHES = 20;
    private static final int SSD_CONTEXT_CHARS = 24;
    private static final int MIN_STORAGE_GB = 100;
    private static final int GB_PER_TB = 1000;

    private final SearchCriteria criteria;

    public SpecParser(SearchCriteria criteria) {
        this.criteria = criteria;
    }

    public Specs parse(String text) {
        return new Specs(screen(text), ram(text), ssd(text));
    }

    public Match screen(String text) {
        List<Double> values = new ArrayList<>();
        collectSizes(SIZE.matcher(text), values);
        collectSizes(SIZE_LABEL.matcher(text), values);
        values.removeIf(v -> v < MIN_PLAUSIBLE_INCHES || v > MAX_PLAUSIBLE_INCHES);
        if (values.isEmpty()) {
            return Match.UNKNOWN;
        }
        return Match.of(values.stream().anyMatch(v -> v >= criteria.screenMin() && v <= criteria.screenMax()));
    }

    private static void collectSizes(Matcher m, List<Double> out) {
        while (m.find()) {
            out.add(Double.parseDouble(m.group(1).replace(",", ".")));
        }
    }

    public Match ram(String text) {
        List<Integer> values = new ArrayList<>();
        Matcher m = GB.matcher(text);
        while (m.find()) {
            int v = Integer.parseInt(m.group(1));
            if (RAM_VALUES.contains(v)) {
                values.add(v);
            }
        }
        if (values.isEmpty()) {
            return Match.UNKNOWN;
        }
        return Match.of(values.stream().anyMatch(v -> v >= criteria.minRamGb()));
    }

    private List<Integer> storageValues(String segment) {
        List<Integer> out = new ArrayList<>();
        Matcher gb = GB.matcher(segment);
        while (gb.find()) {
            int v = Integer.parseInt(gb.group(1));
            if (!RAM_VALUES.contains(v) && v >= MIN_STORAGE_GB) {
                out.add(v);
            }
        }
        Matcher tb = TB.matcher(segment);
        while (tb.find()) {
            out.add((int) (Double.parseDouble(tb.group(1).replace(",", ".")) * GB_PER_TB));
        }
        Matcher attr = SSD_ATTR.matcher(segment);
        while (attr.find()) {
            out.add(Integer.parseInt(attr.group(1)));
        }
        return out;
    }

    public Match ssd(String text) {
        Matcher word = SSD_WORD.matcher(text);
        boolean mentionsSsd = false;
        boolean found = false;
        while (word.find()) {
            mentionsSsd = true;
            int from = Math.max(0, word.start() - SSD_CONTEXT_CHARS);
            int to = Math.min(text.length(), word.end() + SSD_CONTEXT_CHARS);
            List<Integer> values = storageValues(text.substring(from, to));
            if (!values.isEmpty()) {
                found = true;
                if (values.stream().anyMatch(v -> v >= criteria.minSsdGb())) {
                    return Match.YES;
                }
            }
        }
        if (mentionsSsd && found) {
            return Match.NO;
        }
        List<Integer> values = storageValues(text);   // няма дума SSD (напр. "16GB/512GB")
        if (values.isEmpty()) {
            return Match.UNKNOWN;
        }
        return Match.of(values.stream().anyMatch(v -> v >= criteria.minSsdGb()));
    }
}

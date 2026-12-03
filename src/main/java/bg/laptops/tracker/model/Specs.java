package bg.laptops.tracker.model;

import java.util.List;

/** Резултат от проверката на екран / RAM / SSD. Неизменяем обект. */
public record Specs(Match screen, Match ram, Match ssd) {

    public static final Specs UNKNOWN = new Specs(Match.UNKNOWN, Match.UNKNOWN, Match.UNKNOWN);

    private List<Match> all() {
        return List.of(screen, ram, ssd);
    }

    public boolean allMatch() {
        return all().stream().allMatch(m -> m == Match.YES);
    }

    public boolean anyMismatch() {
        return all().contains(Match.NO);
    }

    public boolean hasUnknown() {
        return all().contains(Match.UNKNOWN);
    }

    /** Допълва неизвестните полета от друг резултат (напр. от страницата на продукта). */
    public Specs fillUnknownFrom(Specs other) {
        return new Specs(
                screen == Match.UNKNOWN ? other.screen : screen,
                ram == Match.UNKNOWN ? other.ram : ram,
                ssd == Match.UNKNOWN ? other.ssd : ssd);
    }

    /** Компактен запис за файловия кеш, напр. "YNU". */
    public String encode() {
        return "" + screen.name().charAt(0) + ram.name().charAt(0) + ssd.name().charAt(0);
    }

    public static Specs decode(String code) {
        if (code == null || code.length() != 3) {
            return UNKNOWN;
        }
        return new Specs(decodeOne(code.charAt(0)), decodeOne(code.charAt(1)), decodeOne(code.charAt(2)));
    }

    private static Match decodeOne(char c) {
        return switch (c) {
            case 'Y' -> Match.YES;
            case 'N' -> Match.NO;
            default -> Match.UNKNOWN;
        };
    }
}

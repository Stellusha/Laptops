package bg.laptops.tracker.service;

import bg.laptops.tracker.model.EventType;
import bg.laptops.tracker.model.PriceComparison;
import bg.laptops.tracker.model.PriceEvent;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Съставя отчета (текст + HTML) със седмично сравнение на цените. */
public class ReportService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private final int topN;
    private final String filterDescription;

    public ReportService(int topN, String filterDescription) {
        this.topN = topN;
        this.filterDescription = filterDescription;
    }

    public Report build(LocalDate day, int days, List<PriceComparison> all, List<PriceEvent> runEvents) {
        List<PriceComparison> drops = ComparisonService.biggestDrops(all, topN);
        List<PriceComparison> rises = ComparisonService.biggestRises(all, topN);
        List<PriceComparison> cheapest = ComparisonService.cheapest(all, topN);
        long newCount = runEvents.stream().filter(e -> e.type() == EventType.NEW).count();
        long dropEvents = runEvents.stream().filter(e -> e.type() == EventType.DROP).count();

        String title = "Отчет за лаптопи - " + day.format(DAY) + " (сравнение за " + days + " дни)";
        String subject = dropEvents > 0
                ? "Лаптопи: " + dropEvents + " спада на цени"
                : "Лаптопи: дневен отчет";

        StringBuilder t = new StringBuilder();
        StringBuilder h = new StringBuilder();
        t.append(title).append('\n')
                .append("Следени лаптопи: ").append(all.size())
                .append(" | поевтинели за ").append(days).append(" дни: ").append(drops.size())
                .append(" | нови днес: ").append(newCount).append('\n')
                .append("Филтри: ").append(filterDescription).append("\n\n");
        h.append("<h2>").append(esc(title)).append("</h2>")
                .append("<p>Следени лаптопи: <b>").append(all.size()).append("</b> &middot; нови днес: <b>")
                .append(newCount).append("</b><br><small>Филтри: ").append(esc(filterDescription)).append("</small></p>");

        section(t, h, "📉 Най-големи спадове за " + days + " дни", drops);
        section(t, h, "📈 Най-големи повишения за " + days + " дни", rises);
        section(t, h, "💶 Най-евтини в момента", cheapest);
        return new Report(subject, t.toString(), h.toString());
    }

    private void section(StringBuilder t, StringBuilder h, String title, List<PriceComparison> rows) {
        if (rows.isEmpty()) {
            return;
        }
        t.append(title).append('\n').append("-".repeat(title.length())).append('\n');
        h.append("<h3>").append(esc(title)).append("</h3>")
                .append("<table border='1' cellpadding='6' cellspacing='0' style='border-collapse:collapse'>")
                .append("<tr><th>Сега</th><th>Преди</th><th>Промяна</th><th>Магазин</th><th>Модел</th></tr>");
        for (PriceComparison c : rows) {
            String change = signed(c.change()) + " (" + signed(c.changePct()) + "%)";
            t.append(String.format(Locale.ROOT, "%8.2f € (преди %.2f, %s) [%s] %s%n    %s%n",
                    c.currentPrice(), c.baselinePrice(), change, c.shopCode(), c.name(), c.url()));
            h.append("<tr><td><b>").append(money(c.currentPrice())).append("</b></td><td>")
                    .append(money(c.baselinePrice())).append("</td><td>").append(esc(change)).append("</td><td>")
                    .append(esc(c.shopCode())).append("</td><td><a href=\"").append(esc(c.url())).append("\">")
                    .append(esc(c.name())).append("</a></td></tr>");
        }
        t.append('\n');
        h.append("</table>");
    }

    private static String money(BigDecimal v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }

    private static String signed(BigDecimal v) {
        return (v.signum() > 0 ? "+" : "") + v.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}

package bg.laptops.tracker.web;

import bg.laptops.tracker.config.SearchCriteria;
import bg.laptops.tracker.config.SearchCriteriaSettings;
import bg.laptops.tracker.model.PriceComparison;
import bg.laptops.tracker.model.PriceEvent;
import bg.laptops.tracker.model.PricePoint;
import bg.laptops.tracker.model.WeeklySummary;
import bg.laptops.tracker.service.ComparisonService;
import bg.laptops.tracker.util.Json;
import bg.laptops.tracker.util.Log;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * REST API + уеб табло (вграденият HttpServer на JDK, без външни зависимости).
 * <pre>
 * GET  /                       уеб табло
 * GET  /health                 проверка за жизненост (Docker healthcheck)
 * GET  /api/comparison?days=7  седмично сравнение на цените
 * GET  /api/summary?days=7     обобщение + статистика по магазини
 * GET  /api/laptops/{id}/history?days=7
 * GET  /api/events?limit=20    последни събития
 * GET/PUT /api/settings        критерии за търсене на лаптопи
 * POST /api/run                ръчно пускане на обхождането
 * </pre>
 */
public class ApiServer implements AutoCloseable {

    private static final int MIN_DAYS = 1;
    private static final int MAX_DAYS = 90;
    private static final int MAX_HISTORY_DAYS = 365;
    private static final int DEFAULT_EVENTS = 20;
    private static final int MAX_EVENTS = 200;
    private static final int WORKER_THREADS = 4;

    private final HttpServer server;
    private final ComparisonService comparison;
    private final Runnable runJob;
    private final int defaultDays;
    private final SearchCriteriaSettings searchCriteriaSettings;
    private final AtomicBoolean running = new AtomicBoolean(false);

    public ApiServer(int port, ComparisonService comparison, Runnable runJob, int defaultDays,
                     SearchCriteriaSettings searchCriteriaSettings) throws IOException {
        this.comparison = comparison;
        this.runJob = runJob;
        this.defaultDays = defaultDays;
        this.searchCriteriaSettings = searchCriteriaSettings;
        this.server = HttpServer.create(new InetSocketAddress(port), 0);
        server.setExecutor(Executors.newFixedThreadPool(WORKER_THREADS));
        server.createContext("/", safe(this::handleIndex));
        server.createContext("/health", safe(ex -> json(ex, 200, Map.of("status", "UP"))));
        server.createContext("/api/comparison", safe(this::handleComparison));
        server.createContext("/api/summary", safe(this::handleSummary));
        server.createContext("/api/laptops/", safe(this::handleHistory));
        server.createContext("/api/events", safe(this::handleEvents));
        server.createContext("/api/run", safe(this::handleRun));
        server.createContext("/api/settings", safe(this::handleSettings));
    }

    public void start() {
        server.start();
        Log.info("Уеб таблото е на http://localhost:%d", server.getAddress().getPort());
    }

    public int port() {
        return server.getAddress().getPort();
    }

    @Override
    public void close() {
        server.stop(0);
    }

    /** Обвивка: всяка неочаквана грешка (напр. от базата) става чист HTTP 500 вместо прекъсната връзка. */
    private HttpHandler safe(HttpHandler delegate) {
        return ex -> {
            try {
                delegate.handle(ex);
            } catch (RuntimeException e) {
                Log.error("Грешка в %s: %s", ex.getRequestURI(), e.getMessage());
                send(ex, 500, "application/json; charset=UTF-8",
                        "{\"error\":\"Вътрешна грешка\"}".getBytes(StandardCharsets.UTF_8));
            }
        };
    }

    // ---- handlers ----------------------------------------------------------------------------

    private void handleIndex(HttpExchange ex) throws IOException {
        if (!"/".equals(ex.getRequestURI().getPath())) {
            json(ex, 404, Map.of("error", "Не е намерено"));
            return;
        }
        try (InputStream in = ApiServer.class.getResourceAsStream("/web/index.html")) {
            byte[] body = in == null ? "dashboard missing".getBytes(StandardCharsets.UTF_8) : in.readAllBytes();
            send(ex, 200, "text/html; charset=UTF-8", body);
        }
    }

    private void handleComparison(HttpExchange ex) throws IOException {
        if (!requireMethod(ex, "GET")) {
            return;
        }
        int days = intParam(ex, "days", defaultDays, MIN_DAYS, MAX_DAYS);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (PriceComparison c : comparison.compare(days)) {
            rows.add(toMap(c));
        }
        json(ex, 200, rows);
    }

    private void handleSummary(HttpExchange ex) throws IOException {
        if (!requireMethod(ex, "GET")) {
            return;
        }
        int days = intParam(ex, "days", defaultDays, MIN_DAYS, MAX_DAYS);
        json(ex, 200, summaryToMap(comparison.summary(days)));
    }

    private void handleHistory(HttpExchange ex) throws IOException {
        if (!requireMethod(ex, "GET")) {
            return;
        }
        // /api/laptops/{id}/history
        String[] parts = ex.getRequestURI().getPath().split("/");
        if (parts.length != 5 || !"history".equals(parts[4])) {
            json(ex, 404, Map.of("error", "Не е намерено"));
            return;
        }
        long id;
        try {
            id = Long.parseLong(parts[3]);
        } catch (NumberFormatException e) {
            json(ex, 400, Map.of("error", "Невалиден идентификатор"));
            return;
        }
        int days = intParam(ex, "days", defaultDays, MIN_DAYS, MAX_HISTORY_DAYS);
        List<Map<String, Object>> points = new ArrayList<>();
        for (PricePoint p : comparison.history(id, days)) {
            points.add(Map.of("date", p.date(), "price", p.price()));
        }
        json(ex, 200, points);
    }

    private void handleEvents(HttpExchange ex) throws IOException {
        if (!requireMethod(ex, "GET")) {
            return;
        }
        int limit = intParam(ex, "limit", DEFAULT_EVENTS, 1, MAX_EVENTS);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (PriceEvent e : comparison.recentEvents(limit)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("type", e.type());
            m.put("date", e.date());
            m.put("shop", e.shopCode());
            m.put("name", e.name());
            m.put("url", e.url());
            m.put("oldPrice", e.oldPrice());
            m.put("newPrice", e.newPrice());
            m.put("lowestEver", e.lowestEver());
            rows.add(m);
        }
        json(ex, 200, rows);
    }

    private void handleRun(HttpExchange ex) throws IOException {
        if (!requireMethod(ex, "POST")) {
            return;
        }
        if (!running.compareAndSet(false, true)) {
            json(ex, 409, Map.of("error", "Обхождането вече върви"));
            return;
        }
        Thread worker = new Thread(() -> {
            try {
                runJob.run();
            } catch (RuntimeException e) {
                Log.error("Ръчното пускане се провали: %s", e.getMessage());
            } finally {
                running.set(false);
            }
        }, "manual-run");
        worker.setDaemon(true);
        worker.start();
        json(ex, 202, Map.of("status", "Обхождането е стартирано"));
    }

    private void handleSettings(HttpExchange ex) throws IOException {
        if ("GET".equals(ex.getRequestMethod())) {
            json(ex, 200, criteriaToMap(searchCriteriaSettings.current()));
            return;
        }
        if (!requireMethod(ex, "PUT")) {
            return;
        }
        try {
            SearchCriteria updated = searchCriteriaSettings.update(parseForm(ex));
            json(ex, 200, criteriaToMap(updated));
        } catch (IllegalArgumentException e) {
            json(ex, 400, Map.of("error", e.getMessage()));
        }
    }

    private static Map<String, String> parseForm(HttpExchange ex) throws IOException {
        String contentType = ex.getRequestHeaders().getFirst("Content-Type");
        if (contentType == null || !contentType.toLowerCase().startsWith("application/x-www-form-urlencoded")) {
            throw new IllegalArgumentException("Settings must use application/x-www-form-urlencoded.");
        }
        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Map<String, String> values = new HashMap<>();
        for (String pair : body.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            String[] parts = pair.split("=", 2);
            String key = URLDecoder.decode(parts[0], StandardCharsets.UTF_8);
            String value = URLDecoder.decode(parts.length == 2 ? parts[1] : "", StandardCharsets.UTF_8);
            if (values.putIfAbsent(key, value) != null) {
                throw new IllegalArgumentException("Duplicate setting: " + key);
            }
        }
        return values;
    }

    private static Map<String, Object> criteriaToMap(SearchCriteria criteria) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("screenMin", criteria.screenMin());
        out.put("screenMax", criteria.screenMax());
        out.put("minRamGb", criteria.minRamGb());
        out.put("minSsdGb", criteria.minSsdGb());
        out.put("minPrice", criteria.minPrice());
        out.put("maxPrice", criteria.maxPrice());
        return out;
    }

    // ---- помощни -----------------------------------------------------------------------------

    private static Map<String, Object> toMap(PriceComparison c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.laptopId());
        m.put("shop", c.shopCode());
        m.put("name", c.name());
        m.put("url", c.url());
        m.put("currentPrice", c.currentPrice());
        m.put("basePrice", c.baselinePrice());
        m.put("baseDate", c.baselineDate());
        m.put("minPrice", c.minPrice());
        m.put("maxPrice", c.maxPrice());
        m.put("avgPrice", c.avgPrice());
        m.put("change", c.change());
        m.put("changePct", c.changePct());
        m.put("trend", c.trend());
        m.put("daysTracked", c.daysTracked());
        return m;
    }

    private static Map<String, Object> summaryToMap(WeeklySummary summary) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("days", summary.days());
        out.put("laptops", summary.laptops());
        out.put("drops", summary.drops());
        out.put("rises", summary.rises());
        out.put("unchanged", summary.unchanged());
        out.put("newLaptops", summary.newLaptops());
        out.put("cheapest", summary.cheapest());
        List<Map<String, Object>> shops = new ArrayList<>();
        for (WeeklySummary.ShopSummary s : summary.shops()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("shop", s.shop());
            m.put("laptops", s.laptops());
            m.put("avgPrice", s.avgPrice());
            m.put("avgChangePct", s.avgChangePct());
            shops.add(m);
        }
        out.put("shops", shops);
        return out;
    }

    private static boolean requireMethod(HttpExchange ex, String method) throws IOException {
        if (method.equals(ex.getRequestMethod())) {
            return true;
        }
        json(ex, 405, Map.of("error", "Позволен метод: " + method));
        return false;
    }

    static int intParam(HttpExchange ex, String name, int def, int min, int max) {
        String query = ex.getRequestURI().getRawQuery();
        if (query != null) {
            for (String pair : query.split("&")) {
                String[] kv = pair.split("=", 2);
                if (kv.length == 2 && kv[0].equals(name)) {
                    try {
                        return Math.max(min, Math.min(max, Integer.parseInt(kv[1])));
                    } catch (NumberFormatException e) {
                        return def;
                    }
                }
            }
        }
        return def;
    }

    private static void json(HttpExchange ex, int status, Object body) throws IOException {
        send(ex, status, "application/json; charset=UTF-8", Json.write(body).getBytes(StandardCharsets.UTF_8));
    }

    private static void send(HttpExchange ex, int status, String contentType, byte[] body) throws IOException {
        ex.getResponseHeaders().set("Content-Type", contentType);
        ex.sendResponseHeaders(status, body.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(body);
        }
    }
}

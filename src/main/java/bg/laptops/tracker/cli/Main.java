package bg.laptops.tracker.cli;

import bg.laptops.tracker.config.AppConfig;
import bg.laptops.tracker.config.ShopDefinition;
import bg.laptops.tracker.model.PriceComparison;
import bg.laptops.tracker.model.ScrapedLaptop;
import bg.laptops.tracker.scraper.ScrapeResult;
import bg.laptops.tracker.scraper.ShopScraper;
import bg.laptops.tracker.service.DailyScheduler;
import bg.laptops.tracker.service.DemoDataSeeder;
import bg.laptops.tracker.service.Report;
import bg.laptops.tracker.util.Log;
import bg.laptops.tracker.web.ApiServer;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Входна точка. Команди: serve | run | compare | report | scrape-test | seed-demo | init-db | help. */
public final class Main {

    private static final String HELP = """
            Laptop Price Tracker

            Употреба: java -jar laptop-tracker.jar <команда> [опции]

              serve                  уеб табло + REST API + дневно автоматично обхождане (по подразбиране)
              run [--email]          еднократно обхождане на магазините и запис в базата
              compare [--days N]     таблица със сравнение на цените спрямо преди N дни (по подразб. 7)
              report [--email]       отчет за седмичните промени (на екрана или по имейл)
              scrape-test <магазин>  проба на един магазин БЕЗ запис в базата
              seed-demo              попълва базата с демо лаптопи и 7-дневна история
              init-db                създава таблиците
              health                 проверява дали уеб сървърът отговаря (за Docker healthcheck)
              help                   тази помощ

            Настройки: променливи на средата (виж .env.example).
            """;

    private static final int EXIT_BAD_INPUT = 2;

    private Main() {
    }

    public static void main(String[] args) throws Exception {
        try {
            run(args);
        } catch (IllegalArgumentException e) {      // невалидна настройка или опция - ясно съобщение, без stack trace
            System.err.println("Грешка: " + e.getMessage());
            System.exit(EXIT_BAD_INPUT);
        }
    }

    private static void run(String[] args) throws Exception {
        String command = args.length == 0 ? "serve" : args[0];
        List<String> rest = args.length <= 1 ? List.of() : List.of(args).subList(1, args.length);

        if (command.equals("help") || command.equals("--help") || command.equals("-h")) {
            System.out.print(HELP);
            return;
        }
        if (command.equals("health")) {
            System.exit(healthCheck(AppConfig.fromEnv().httpPort()) ? 0 : 1);
        }
        Application app = new Application(AppConfig.fromEnv());
        switch (command) {
            case "serve" -> serve(app);
            case "run" -> {
                app.prepareDatabase();
                app.runAndReport(rest.contains("--email"));
            }
            case "compare" -> {
                int days = intOption(rest, "--days", app.config().comparisonDays());   // първо проверяваме входа
                app.prepareDatabase();
                compare(app, days);
            }
            case "report" -> {
                app.prepareDatabase();
                report(app, rest.contains("--email"));
            }
            case "scrape-test" -> scrapeTest(app, rest);
            case "seed-demo" -> {
                app.prepareDatabase();
                int n = new DemoDataSeeder(app.repository(), app.clock(), app.config().comparisonDays()).seed();
                Log.info("Добавени са %d демо лаптопа с история за %d дни.", n, app.config().comparisonDays());
            }
            case "init-db" -> app.prepareDatabase();
            default -> {
                System.err.println("Непозната команда: " + command + "\n");
                System.err.print(HELP);
                System.exit(EXIT_BAD_INPUT);
            }
        }
    }

    /** Връща true, ако GET /health отговаря с 200. */
    private static boolean healthCheck(int port) {
        try {
            var request = java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + "/health"))
                    .timeout(java.time.Duration.ofSeconds(4)).GET().build();
            return java.net.http.HttpClient.newHttpClient()
                    .send(request, java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode() == 200;
        } catch (java.io.IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static void serve(Application app) throws Exception {
        AppConfig cfg = app.config();
        app.prepareDatabase();
        ApiServer server = new ApiServer(cfg.httpPort(), app.comparison(),
                () -> app.runAndReport(cfg.emailConfigured()), cfg.comparisonDays(),
                app.searchCriteriaSettings());
        server.start();
        if (cfg.schedulerEnabled()) {
            new DailyScheduler(() -> app.runAndReport(cfg.emailConfigured()), cfg.runAt(), cfg.zone()).start();
        } else {
            Log.info("Автоматичното пускане е изключено (SCHEDULER_ENABLED=false).");
        }
        Thread.currentThread().join();   // държи процеса жив; HTTP сървърът и планировчикът работят във фонови нишки
    }

    private static void compare(Application app, int days) {
        List<PriceComparison> rows = app.comparison().compare(days);
        if (rows.isEmpty()) {
            System.out.println("Няма данни. Пуснете 'run' или 'seed-demo'.");
            return;
        }
        rows.sort(Comparator.comparing(PriceComparison::changePct));
        System.out.printf(Locale.ROOT, "Сравнение на цените за %d дни (%s)%n%n", days, LocalDate.now(app.clock()));
        System.out.printf(Locale.ROOT, "%-12s %9s %9s %9s %8s %9s %9s  %s%n",
                "Магазин", "Сега", "Преди", "Промяна", "%", "Мин", "Макс", "Модел");
        for (PriceComparison c : rows) {
            System.out.printf(Locale.ROOT, "%-12s %9.2f %9.2f %+9.2f %+7.2f%% %9.2f %9.2f  %s%n",
                    c.shopCode(), c.currentPrice(), c.baselinePrice(), c.change(), c.changePct(),
                    c.minPrice(), c.maxPrice(), truncate(c.name(), 60));
        }
    }

    private static void report(Application app, boolean email) {
        Report report = app.buildReport(List.of());
        System.out.println(report.text());
        if (email) {
            app.emailSender().ifPresentOrElse(
                    s -> s.send(report.subject(), report.text(), report.html()),
                    () -> Log.warn("Липсват SMTP_USER / SMTP_PASS / MAIL_TO - имейлът не е изпратен."));
        }
    }

    private static void scrapeTest(Application app, List<String> args) {
        List<String> codes = app.config().shops().stream().map(ShopDefinition::code).toList();
        if (args.isEmpty() || !codes.contains(args.get(0))) {
            System.err.println("Посочете магазин. Налични: " + String.join(", ", codes));
            System.exit(EXIT_BAD_INPUT);
        }
        ShopScraper scraper = app.scrapers().stream().filter(s -> s.code().equals(args.get(0))).findFirst().orElseThrow();
        ScrapeResult result = scraper.scrape();
        result.laptops().stream().sorted(Comparator.comparing(ScrapedLaptop::price)).forEach(l ->
                System.out.printf(Locale.ROOT, "%8.2f EUR  %s%n           %s%n", l.price(), truncate(l.name(), 90), l.url()));
        System.out.println("\nОбщо подходящи: " + result.laptops().size());
    }

    private static int intOption(List<String> args, String name, int def) {
        int i = args.indexOf(name);
        if (i < 0) {
            return def;
        }
        if (i + 1 >= args.size()) {
            throw new IllegalArgumentException("след " + name + " очаквам число");
        }
        try {
            int value = Integer.parseInt(args.get(i + 1));
            if (value < 1) {
                throw new IllegalArgumentException(name + " трябва да е поне 1, а е: " + value);
            }
            return value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + " трябва да е цяло число, а е: '" + args.get(i + 1) + "'");
        }
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}

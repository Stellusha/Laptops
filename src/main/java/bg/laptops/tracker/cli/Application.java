package bg.laptops.tracker.cli;

import bg.laptops.tracker.config.AppConfig;
import bg.laptops.tracker.config.SearchCriteriaSettings;
import bg.laptops.tracker.model.EventType;
import bg.laptops.tracker.model.PriceEvent;
import bg.laptops.tracker.notify.CompositeNotifier;
import bg.laptops.tracker.notify.ConsoleNotifier;
import bg.laptops.tracker.notify.EmailSender;
import bg.laptops.tracker.notify.Notifier;
import bg.laptops.tracker.notify.SmtpEmailSender;
import bg.laptops.tracker.notify.TelegramNotifier;
import bg.laptops.tracker.parser.PriceParser;
import bg.laptops.tracker.parser.SpecParser;
import bg.laptops.tracker.repository.Database;
import bg.laptops.tracker.repository.JdbcPriceRepository;
import bg.laptops.tracker.repository.PriceRepository;
import bg.laptops.tracker.scraper.JsoupHtmlFetcher;
import bg.laptops.tracker.scraper.ScraperContext;
import bg.laptops.tracker.scraper.ScraperFactory;
import bg.laptops.tracker.scraper.ShopScraper;
import bg.laptops.tracker.scraper.SpecCache;
import bg.laptops.tracker.service.ComparisonService;
import bg.laptops.tracker.service.Report;
import bg.laptops.tracker.service.ReportService;
import bg.laptops.tracker.service.RunSummary;
import bg.laptops.tracker.service.TrackingService;
import bg.laptops.tracker.util.Log;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Composition root - единственото място, където се създават и свързват всички обекти
 * (ръчно внедряване на зависимости, без framework).
 */
public class Application {

    private static final int DB_WAIT_ATTEMPTS = 30;
    private static final long DB_WAIT_DELAY_MS = 2000;

    private final AppConfig config;
    private final Clock clock;
    private final Database database;
    private final PriceRepository repository;
    private final ComparisonService comparisonService;
    private final SearchCriteriaSettings searchCriteriaSettings;
    private final Optional<EmailSender> emailSender;
    private final Object runLock = new Object();

    public Application(AppConfig config) {
        this.config = config;
        this.clock = Clock.system(config.zone());
        this.database = new Database(config.dbUrl(), config.dbUser(), config.dbPassword());
        this.repository = new JdbcPriceRepository(database);
        this.comparisonService = new ComparisonService(repository, clock);
        this.searchCriteriaSettings = new SearchCriteriaSettings(config.criteria(),
                config.specCacheFile().resolveSibling("search_criteria.properties"));
        this.emailSender = config.emailConfigured()
                ? Optional.of(new SmtpEmailSender(config.smtpHost(), config.smtpPort(), config.smtpUser(),
                config.smtpPassword(), config.mailTo()))
                : Optional.empty();
    }

    public AppConfig config() {
        return config;
    }

    public Clock clock() {
        return clock;
    }

    public PriceRepository repository() {
        return repository;
    }

    public ComparisonService comparison() {
        return comparisonService;
    }

    public SearchCriteriaSettings searchCriteriaSettings() {
        return searchCriteriaSettings;
    }

    public ReportService reports() {
        return new ReportService(config.reportTopN(), searchCriteriaSettings.current().description());
    }

    public Optional<EmailSender> emailSender() {
        return emailSender;
    }

    /** Чака базата и създава таблиците, ако ги няма. */
    public void prepareDatabase() {
        database.waitUntilReady(DB_WAIT_ATTEMPTS, DB_WAIT_DELAY_MS);
        database.initSchema();
    }

    public List<ShopScraper> scrapers() {
        var criteria = searchCriteriaSettings.current();
        ScraperContext ctx = new ScraperContext(
                new JsoupHtmlFetcher(config.fetchDelayMs()),
                new PriceParser(criteria),
                new SpecParser(criteria),
                new SpecCache(config.specCacheFile()),
                criteria);
        return ScraperFactory.createAll(config.shops(), ctx);
    }

    public Notifier notifier() {
        List<Notifier> channels = new ArrayList<>();
        channels.add(new ConsoleNotifier());
        if (config.telegramConfigured()) {
            channels.add(new TelegramNotifier(config.telegramToken(), config.telegramChatId()));
        }
        return new CompositeNotifier(channels);
    }

    /** Пълно пускане: обхождане, запис, седмично сравнение, отчет (и имейл, ако е настроен). */
    public RunSummary runAndReport(boolean sendEmail) {
        synchronized (runLock) {
            TrackingService tracking = new TrackingService(scrapers(), repository, notifier(), clock);
            RunSummary summary = tracking.runOnce();
            Log.info("Готово: %d лаптопа, %d нови, %d спада, %d повишения.", summary.totalFound(),
                    summary.count(EventType.NEW),
                    summary.count(EventType.DROP),
                    summary.count(EventType.RISE));
            if (sendEmail) {
                sendReport(summary);
            }
            return summary;
        }
    }

    public Report buildReport(List<PriceEvent> events) {
        int days = config.comparisonDays();
        return reports().build(LocalDate.now(clock), days, comparisonService.compare(days), events);
    }

    private void sendReport(RunSummary summary) {
        Report report = buildReport(summary.events());
        if (emailSender.isEmpty()) {
            Log.warn("Липсват SMTP_USER / SMTP_PASS / MAIL_TO - имейлът не е изпратен.");
            return;
        }
        emailSender.get().send(report.subject(), report.text(), report.html());
    }
}

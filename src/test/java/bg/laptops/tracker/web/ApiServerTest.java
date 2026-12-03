package bg.laptops.tracker.web;

import bg.laptops.tracker.config.SearchCriteria;
import bg.laptops.tracker.config.SearchCriteriaSettings;
import bg.laptops.tracker.repository.InMemoryPriceRepository;
import bg.laptops.tracker.service.ComparisonService;
import bg.laptops.tracker.service.DemoDataSeeder;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiServerTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-11-30T10:00:00Z"), ZoneOffset.UTC);
    private final HttpClient http = HttpClient.newHttpClient();
    private ApiServer server;
    private CountDownLatch jobStarted;
    private SearchCriteriaSettings searchCriteriaSettings;

    @TempDir
    Path tempDir;

    @BeforeEach
    void start() throws Exception {
        InMemoryPriceRepository repo = new InMemoryPriceRepository();
        new DemoDataSeeder(repo, clock, 7).seed();
        jobStarted = new CountDownLatch(1);
        searchCriteriaSettings = new SearchCriteriaSettings(SearchCriteria.defaults(),
                tempDir.resolve("search_criteria.properties"));
        server = new ApiServer(0, new ComparisonService(repo, clock), () -> jobStarted.countDown(), 7,
                searchCriteriaSettings);
        server.start();
    }

    @AfterEach
    void stop() {
        server.close();
    }

    private HttpResponse<String> get(String path) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + server.port() + path)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void healthAndDashboard() throws Exception {
        assertEquals(200, get("/health").statusCode());
        HttpResponse<String> index = get("/");
        assertEquals(200, index.statusCode());
        assertTrue(index.body().contains("Laptop Price Tracker"));
        assertEquals(404, get("/nope").statusCode());
    }

    @Test
    void comparisonEndpointReturnsJsonArray() throws Exception {
        HttpResponse<String> r = get("/api/comparison?days=7");
        assertEquals(200, r.statusCode());
        assertTrue(r.headers().firstValue("Content-Type").orElse("").startsWith("application/json"));
        assertTrue(r.body().startsWith("[{") && r.body().contains("\"changePct\"") && r.body().contains("\"trend\""));
    }

    @Test
    void summaryHasCountsAndShops() throws Exception {
        String body = get("/api/summary").body();
        assertTrue(body.contains("\"laptops\":12") && body.contains("\"shops\":["));
    }

    @Test
    void historyEndpointValidatesInput() throws Exception {
        assertEquals(200, get("/api/laptops/1/history?days=7").statusCode());
        assertEquals(400, get("/api/laptops/abc/history").statusCode());
        assertEquals(404, get("/api/laptops/1/other").statusCode());
    }

    @Test
    void eventsEndpoint() throws Exception {
        assertEquals(200, get("/api/events?limit=5").statusCode());
    }

    @Test
    void settingsCanBeReadUpdatedAndPersisted() throws Exception {
        assertTrue(get("/api/settings").body().contains("\"minRamGb\":16"));
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + server.port() + "/api/settings"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .PUT(HttpRequest.BodyPublishers.ofString(
                        "screenMin=15&screenMax=16&minRamGb=32&minSsdGb=1000&minPrice=500&maxPrice=2000"))
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"minRamGb\":32"));
        assertEquals(32, new SearchCriteriaSettings(SearchCriteria.defaults(),
                tempDir.resolve("search_criteria.properties")).current().minRamGb());
    }

    @Test
    void settingsRejectInvalidRanges() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + server.port() + "/api/settings"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .PUT(HttpRequest.BodyPublishers.ofString(
                        "screenMin=17&screenMax=15&minRamGb=32&minSsdGb=1000&minPrice=500&maxPrice=2000"))
                .build();
        assertEquals(400, http.send(request, HttpResponse.BodyHandlers.ofString()).statusCode());
    }

    @Test
    void runEndpointNeedsPostAndStartsJob() throws Exception {
        assertEquals(405, get("/api/run").statusCode());
        HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + server.port() + "/api/run"))
                .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(202, r.statusCode());
        assertTrue(jobStarted.await(3, TimeUnit.SECONDS));
    }
}

package bg.laptops.tracker.scraper;

import bg.laptops.tracker.util.Log;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;

/** HTTP клиент (java.net.http) + Jsoup за разчитане. Прави пауза между заявките, за да не товари магазина. */
public class JsoupHtmlFetcher implements HtmlFetcher {

    private static final String USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/124.0 Safari/537.36";

    private static final int HTTP_OK = 200;
    private static final int HTTP_FORBIDDEN = 403;
    private static final int HTTP_TOO_MANY_REQUESTS = 429;
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(25);

    private final HttpClient client = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(CONNECT_TIMEOUT)
            .build();
    private final long delayMs;

    public JsoupHtmlFetcher(long delayMs) {
        this.delayMs = delayMs;
    }

    @Override
    public Optional<Document> fetch(String url) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(REQUEST_TIMEOUT)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept-Language", "bg,en;q=0.8")
                    .GET().build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            pause();
            if (response.statusCode() != HTTP_OK) {
                int code = response.statusCode();
                Log.warn("   %s -> HTTP %d%s", url, code,
                        code == HTTP_FORBIDDEN || code == HTTP_TOO_MANY_REQUESTS ? " (вероятно блокиран достъп)" : "");
                return Optional.empty();
            }
            return Optional.of(Jsoup.parse(response.body(), url));
        } catch (IOException | IllegalArgumentException e) {
            Log.warn("   грешка при %s: %s", url, e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : " - " + e.getMessage()));
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }

    private void pause() throws InterruptedException {
        if (delayMs > 0) {
            Thread.sleep(delayMs);
        }
    }
}

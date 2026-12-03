package bg.laptops.tracker.notify;

import bg.laptops.tracker.model.EventType;
import bg.laptops.tracker.model.PriceEvent;
import bg.laptops.tracker.util.Log;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/** Изпраща съобщение в Telegram чат през Bot API. Известява само за нови лаптопи и спадове. */
public class TelegramNotifier implements Notifier {

    private static final Duration TIMEOUT = Duration.ofSeconds(15);
    private static final int HTTP_OK = 200;

    private final HttpClient client = HttpClient.newHttpClient();
    private final String token;
    private final String chatId;

    public TelegramNotifier(String token, String chatId) {
        this.token = token;
        this.chatId = chatId;
    }

    @Override
    public void onEvent(PriceEvent event) {
        if (event.type() == EventType.RISE) {
            return;
        }
        String body = "chat_id=" + URLEncoder.encode(chatId, StandardCharsets.UTF_8)
                + "&text=" + URLEncoder.encode(event.message(), StandardCharsets.UTF_8);
        HttpRequest request = HttpRequest.newBuilder(URI.create("https://api.telegram.org/bot" + token + "/sendMessage"))
                .timeout(TIMEOUT)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        try {
            HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() != HTTP_OK) {
                Log.warn("Telegram върна HTTP %d", response.statusCode());
            }
        } catch (IOException e) {
            Log.warn("Telegram: %s", e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

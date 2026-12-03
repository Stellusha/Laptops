package bg.laptops.tracker.util;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/** Помощни методи за работа с адреси. */
public final class UrlUtils {

    private UrlUtils() {
    }

    /** Прави абсолютен адрес и маха параметрите и котвата ("#..."), за да е стабилен идентификатор. */
    public static Optional<String> resolveClean(String base, String href) {
        try {
            String full = URI.create(base).resolve(href.trim()).toString();
            return Optional.of(full.split("#")[0].split("\\?")[0]);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /** Прави абсолютен адрес, като запазва параметрите. */
    public static Optional<String> resolve(String base, String href) {
        try {
            return Optional.of(URI.create(base).resolve(href.trim()).toString());
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /** Добавя / заменя параметър в адреса. */
    public static String withParam(String url, String key, Object value) {
        String noFragment = url.split("#")[0];
        int q = noFragment.indexOf('?');
        String base = q < 0 ? noFragment : noFragment.substring(0, q);
        Map<String, String> params = new LinkedHashMap<>();
        if (q >= 0) {
            for (String pair : noFragment.substring(q + 1).split("&")) {
                if (pair.isEmpty()) {
                    continue;
                }
                int eq = pair.indexOf('=');
                params.put(eq < 0 ? pair : pair.substring(0, eq), eq < 0 ? "" : pair.substring(eq + 1));
            }
        }
        params.put(key, URLEncoder.encode(String.valueOf(value), StandardCharsets.UTF_8));
        return base + "?" + params.entrySet().stream()
                .map(e -> e.getKey() + "=" + e.getValue())
                .collect(Collectors.joining("&"));
    }
}

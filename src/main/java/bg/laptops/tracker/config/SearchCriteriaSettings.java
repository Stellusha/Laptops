package bg.laptops.tracker.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;

/** Search criteria editable from the dashboard and retained between application restarts. */
public class SearchCriteriaSettings {

    private final Path file;
    private final AtomicReference<SearchCriteria> current;

    public SearchCriteriaSettings(SearchCriteria initial, Path file) {
        this.file = file;
        this.current = new AtomicReference<>(load(initial));
    }

    public SearchCriteria current() {
        return current.get();
    }

    public synchronized SearchCriteria update(Map<String, String> values) {
        SearchCriteria criteria = parse(values);
        save(criteria);
        current.set(criteria);
        return criteria;
    }

    private SearchCriteria load(SearchCriteria fallback) {
        if (!Files.exists(file)) {
            return fallback;
        }
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(file)) {
            properties.load(input);
        } catch (IOException e) {
            throw new IllegalStateException("Could not read search criteria from " + file, e);
        }
        Map<String, String> values = new LinkedHashMap<>();
        for (String key : keys()) {
            String value = properties.getProperty(key);
            if (value == null) {
                throw new IllegalStateException("Missing " + key + " in search criteria file " + file);
            }
            values.put(key, value);
        }
        try {
            return parse(values);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("Invalid search criteria in " + file + ": " + e.getMessage(), e);
        }
    }

    private void save(SearchCriteria criteria) {
        Properties properties = new Properties();
        properties.setProperty("screenMin", Double.toString(criteria.screenMin()));
        properties.setProperty("screenMax", Double.toString(criteria.screenMax()));
        properties.setProperty("minRamGb", Integer.toString(criteria.minRamGb()));
        properties.setProperty("minSsdGb", Integer.toString(criteria.minSsdGb()));
        properties.setProperty("minPrice", criteria.minPrice().toPlainString());
        properties.setProperty("maxPrice", criteria.maxPrice().toPlainString());
        try {
            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            try (OutputStream output = Files.newOutputStream(file)) {
                properties.store(output, "Laptop search criteria");
            }
        } catch (IOException e) {
            throw new IllegalStateException("Could not save search criteria to " + file, e);
        }
    }

    private static SearchCriteria parse(Map<String, String> values) {
        double screenMin = decimal(values, "screenMin").doubleValue();
        double screenMax = decimal(values, "screenMax").doubleValue();
        int minRamGb = integer(values, "minRamGb");
        int minSsdGb = integer(values, "minSsdGb");
        BigDecimal minPrice = decimal(values, "minPrice");
        BigDecimal maxPrice = decimal(values, "maxPrice");

        if (!Double.isFinite(screenMin) || !Double.isFinite(screenMax)
                || screenMin < 10 || screenMax > 20 || screenMin > screenMax) {
            throw new IllegalArgumentException("Screen size must be between 10 and 20 inches, with minimum <= maximum.");
        }
        if (minRamGb < 1 || minSsdGb < 1 || minPrice.signum() <= 0 || maxPrice.compareTo(minPrice) <= 0) {
            throw new IllegalArgumentException("RAM, SSD, and minimum price must be positive; maximum price must exceed minimum price.");
        }
        return new SearchCriteria(screenMin, screenMax, minRamGb, minSsdGb, minPrice, maxPrice,
                SearchCriteria.BGN_PER_EUR);
    }

    private static BigDecimal decimal(Map<String, String> values, String key) {
        String value = values.get(key);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Missing value: " + key);
        }
        try {
            return new BigDecimal(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(key + " must be a number.", e);
        }
    }

    private static int integer(Map<String, String> values, String key) {
        String value = values.get(key);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Missing value: " + key);
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(key + " must be a whole number.", e);
        }
    }

    private static String[] keys() {
        return new String[]{"screenMin", "screenMax", "minRamGb", "minSsdGb", "minPrice", "maxPrice"};
    }
}

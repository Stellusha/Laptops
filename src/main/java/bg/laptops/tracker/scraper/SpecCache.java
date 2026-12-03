package bg.laptops.tracker.scraper;

import bg.laptops.tracker.model.Specs;
import bg.laptops.tracker.util.Log;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Файлов кеш на вече прочетените характеристики (адрес -> екран/RAM/SSD), за да не се отварят
 * страниците на продуктите при всяко пускане. Формат: "адрес&lt;TAB&gt;YNU" на ред.
 */
public class SpecCache {

    private final Map<String, Specs> entries = new ConcurrentHashMap<>();
    private final Path file;

    public SpecCache(Path file) {
        this.file = file;
        load();
    }

    /** Кеш само в паметта (за тестове). */
    public static SpecCache inMemory() {
        return new SpecCache(null);
    }

    public Optional<Specs> get(String url) {
        return Optional.ofNullable(entries.get(url));
    }

    public void put(String url, Specs specs) {
        entries.put(url, specs);
    }

    public int size() {
        return entries.size();
    }

    private void load() {
        if (file == null || !Files.exists(file)) {
            return;
        }
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                int tab = line.lastIndexOf('\t');
                if (tab > 0) {
                    entries.put(line.substring(0, tab), Specs.decode(line.substring(tab + 1).trim()));
                }
            }
        } catch (IOException e) {
            Log.warn("Кешът с характеристики не може да се прочете: %s", e.getMessage());
        }
    }

    public synchronized void save() {
        if (file == null) {
            return;
        }
        List<String> lines = new ArrayList<>();
        entries.forEach((url, specs) -> lines.add(url + "\t" + specs.encode()));
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.write(file, lines, StandardCharsets.UTF_8);
        } catch (IOException e) {
            Log.warn("Кешът с характеристики не може да се запише: %s", e.getMessage());
        }
    }
}

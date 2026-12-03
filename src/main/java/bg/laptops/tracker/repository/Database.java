package bg.laptops.tracker.repository;

import bg.laptops.tracker.util.Log;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/** Връзка с PostgreSQL и инициализация на схемата. */
public class Database {

    private final String url;
    private final String user;
    private final String password;

    public Database(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    public Connection connect() throws SQLException {
        return DriverManager.getConnection(url, user, password);
    }

    /** Изчаква базата да е готова (полезно в Docker, където контейнерите стартират паралелно). */
    public void waitUntilReady(int attempts, long delayMs) {
        for (int i = 1; i <= attempts; i++) {
            try {
                connect().close();
                return;
            } catch (SQLException e) {
                Log.warn("Базата още не е готова (опит %d/%d): %s", i, attempts, e.getMessage());
                try {
                    Thread.sleep(delayMs);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Прекъснато изчакване на базата", ie);
                }
            }
        }
        throw new IllegalStateException("Не може да се свърже с базата: " + url);
    }

    /** Изпълнява db/schema.sql (идемпотентен скрипт). */
    public void initSchema() {
        try (InputStream in = Database.class.getResourceAsStream("/db/schema.sql")) {
            if (in == null) {
                throw new IllegalStateException("Липсва ресурсът /db/schema.sql");
            }
            String script = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            try (Connection c = connect(); Statement st = c.createStatement()) {
                st.execute(script);
            }
            Log.info("Схемата на базата е готова.");
        } catch (IOException | SQLException e) {
            throw new IllegalStateException("Грешка при инициализация на схемата: " + e.getMessage(), e);
        }
    }
}

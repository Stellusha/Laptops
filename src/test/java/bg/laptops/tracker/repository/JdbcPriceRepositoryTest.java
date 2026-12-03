package bg.laptops.tracker.repository;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Интеграционни тестове срещу ИСТИНСКИ PostgreSQL (същите договорни тестове).
 * Пускат се само ако е зададена TEST_DB_URL, напр.:
 * TEST_DB_URL=jdbc:postgresql://localhost:5432/laptops_test TEST_DB_USER=laptops TEST_DB_PASSWORD=laptops
 * ВНИМАНИЕ: изчиства таблиците в тестовата база!
 */
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = ".+")
class JdbcPriceRepositoryTest extends PriceRepositoryContract {

    @Override
    protected PriceRepository createEmptyRepository() {
        Database db = new Database(System.getenv("TEST_DB_URL"),
                System.getenv().getOrDefault("TEST_DB_USER", "laptops"),
                System.getenv().getOrDefault("TEST_DB_PASSWORD", "laptops"));
        db.initSchema();
        try (Connection c = db.connect(); Statement st = c.createStatement()) {
            st.execute("TRUNCATE price_events, price_history, laptops RESTART IDENTITY CASCADE");
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        return new JdbcPriceRepository(db);
    }
}

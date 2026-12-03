package bg.laptops.tracker.repository;

import bg.laptops.tracker.model.EventType;
import bg.laptops.tracker.model.PriceComparison;
import bg.laptops.tracker.model.PriceEvent;
import bg.laptops.tracker.model.PricePoint;
import bg.laptops.tracker.model.ScrapedLaptop;
import bg.laptops.tracker.model.StoredLaptop;
import bg.laptops.tracker.model.Trend;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Имплементация върху PostgreSQL чрез чист JDBC (подготвени заявки). */
public class JdbcPriceRepository implements PriceRepository {

    private final Database db;

    public JdbcPriceRepository(Database db) {
        this.db = db;
    }

    @Override
    public StoredLaptop upsertLaptop(ScrapedLaptop l, LocalDate seenOn) {
        String ensureShop = "INSERT INTO shops (code, name) VALUES (?, ?) ON CONFLICT (code) DO NOTHING";
        String upsert = """
                INSERT INTO laptops (shop_id, url, name, first_seen, last_seen)
                VALUES ((SELECT id FROM shops WHERE code = ?), ?, ?, ?, ?)
                ON CONFLICT (url) DO UPDATE SET name = EXCLUDED.name, last_seen = EXCLUDED.last_seen
                RETURNING id, (xmax = 0) AS created
                """;
        try (Connection c = db.connect()) {
            try (PreparedStatement ps = c.prepareStatement(ensureShop)) {
                ps.setString(1, l.shopCode());
                ps.setString(2, l.shopCode());
                ps.executeUpdate();
            }
            try (PreparedStatement ps = c.prepareStatement(upsert)) {
                ps.setString(1, l.shopCode());
                ps.setString(2, l.url());
                ps.setString(3, l.name());
                ps.setDate(4, Date.valueOf(seenOn));
                ps.setDate(5, Date.valueOf(seenOn));
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    return new StoredLaptop(rs.getLong("id"), l.shopCode(), l.url(), l.name(), rs.getBoolean("created"));
                }
            }
        } catch (SQLException e) {
            throw new RepositoryException("upsertLaptop", e);
        }
    }

    @Override
    public Optional<BigDecimal> findPriceBefore(long laptopId, LocalDate date) {
        String sql = "SELECT price FROM price_history WHERE laptop_id = ? AND snapshot_date < ? "
                + "ORDER BY snapshot_date DESC LIMIT 1";
        try (Connection c = db.connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, laptopId);
            ps.setDate(2, Date.valueOf(date));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(rs.getBigDecimal(1)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new RepositoryException("findPriceBefore", e);
        }
    }

    @Override
    public Optional<BigDecimal> findLowestPrice(long laptopId) {
        String sql = "SELECT MIN(price) FROM price_history WHERE laptop_id = ?";
        try (Connection c = db.connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, laptopId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.ofNullable(rs.getBigDecimal(1)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new RepositoryException("findLowestPrice", e);
        }
    }

    @Override
    public void saveSnapshot(long laptopId, LocalDate date, BigDecimal price) {
        String sql = """
                INSERT INTO price_history (laptop_id, snapshot_date, price) VALUES (?, ?, ?)
                ON CONFLICT (laptop_id, snapshot_date) DO UPDATE SET price = EXCLUDED.price, recorded_at = now()
                """;
        try (Connection c = db.connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, laptopId);
            ps.setDate(2, Date.valueOf(date));
            ps.setBigDecimal(3, price);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RepositoryException("saveSnapshot", e);
        }
    }

    @Override
    public boolean saveSnapshotIfAbsent(long laptopId, LocalDate date, BigDecimal price) {
        String sql = "INSERT INTO price_history (laptop_id, snapshot_date, price) VALUES (?, ?, ?) "
                + "ON CONFLICT (laptop_id, snapshot_date) DO NOTHING";
        try (Connection c = db.connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, laptopId);
            ps.setDate(2, Date.valueOf(date));
            ps.setBigDecimal(3, price);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new RepositoryException("saveSnapshotIfAbsent", e);
        }
    }

    @Override
    public boolean saveEvent(PriceEvent e) {
        // RETURNING връща ред само при вмъкване или реална промяна на цената -> тогава известяваме
        String sql = """
                INSERT INTO price_events (laptop_id, event_type, old_price, new_price, lowest_ever, event_date)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (laptop_id, event_date, event_type) DO UPDATE
                   SET old_price = EXCLUDED.old_price, new_price = EXCLUDED.new_price,
                       lowest_ever = EXCLUDED.lowest_ever, created_at = now()
                 WHERE price_events.new_price IS DISTINCT FROM EXCLUDED.new_price
                RETURNING id
                """;
        try (Connection c = db.connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, e.laptopId());
            ps.setString(2, e.type().name());
            ps.setBigDecimal(3, e.oldPrice());
            ps.setBigDecimal(4, e.newPrice());
            ps.setBoolean(5, e.lowestEver());
            ps.setDate(6, Date.valueOf(e.date()));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException ex) {
            throw new RepositoryException("saveEvent", ex);
        }
    }

    @Override
    public List<PriceComparison> compare(int days, LocalDate asOf) {
        String sql = "SELECT * FROM fn_price_comparison(?, ?)";
        try (Connection c = db.connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, days);
            ps.setDate(2, Date.valueOf(asOf));
            List<PriceComparison> out = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new PriceComparison(
                            rs.getLong("laptop_id"),
                            rs.getString("shop_code"),
                            rs.getString("laptop_name"),
                            rs.getString("laptop_url"),
                            rs.getBigDecimal("current_price"),
                            rs.getDate("current_on").toLocalDate(),
                            rs.getBigDecimal("base_price"),
                            rs.getDate("base_on").toLocalDate(),
                            rs.getBigDecimal("min_price"),
                            rs.getBigDecimal("max_price"),
                            rs.getBigDecimal("avg_price"),
                            rs.getBigDecimal("price_change"),
                            rs.getBigDecimal("change_pct"),
                            Trend.valueOf(rs.getString("trend")),
                            rs.getInt("days_tracked")));
                }
            }
            return out;
        } catch (SQLException e) {
            throw new RepositoryException("compare", e);
        }
    }

    @Override
    public List<PricePoint> history(long laptopId, int days, LocalDate asOf) {
        String sql = "SELECT snapshot_date, price FROM price_history "
                + "WHERE laptop_id = ? AND snapshot_date BETWEEN ? AND ? ORDER BY snapshot_date";
        try (Connection c = db.connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, laptopId);
            ps.setDate(2, Date.valueOf(asOf.minusDays(days)));
            ps.setDate(3, Date.valueOf(asOf));
            List<PricePoint> out = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new PricePoint(rs.getDate(1).toLocalDate(), rs.getBigDecimal(2)));
                }
            }
            return out;
        } catch (SQLException e) {
            throw new RepositoryException("history", e);
        }
    }

    @Override
    public List<PriceEvent> recentEvents(int limit) {
        String sql = """
                SELECT e.event_type, e.laptop_id, s.code, l.name, l.url, e.old_price, e.new_price,
                       e.lowest_ever, e.event_date
                FROM price_events e
                JOIN laptops l ON l.id = e.laptop_id
                JOIN shops s ON s.id = l.shop_id
                ORDER BY e.created_at DESC, e.id DESC
                LIMIT ?
                """;
        try (Connection c = db.connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, limit);
            List<PriceEvent> out = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new PriceEvent(EventType.valueOf(rs.getString(1)), rs.getLong(2), rs.getString(3),
                            rs.getString(4), rs.getString(5), rs.getBigDecimal(6), rs.getBigDecimal(7),
                            rs.getBoolean(8), rs.getDate(9).toLocalDate()));
                }
            }
            return out;
        } catch (SQLException e) {
            throw new RepositoryException("recentEvents", e);
        }
    }
}

package bg.laptops.tracker.model;

/** Лаптоп, записан в базата данни. {@code created} е true, ако е добавен при това извикване. */
public record StoredLaptop(long id, String shopCode, String url, String name, boolean created) {
}

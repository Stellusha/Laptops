package bg.laptops.tracker.config;

/**
 * Описание на магазин.
 *
 * @param code      кратък код (ardes, ozone, ...)
 * @param name      име за показване
 * @param startUrl  страница със списък от лаптопи
 * @param linkRegex регулярен израз, по който се разпознават линковете към продукти
 * @param maxPages  колко страници най-много да се обходят
 * @param deepFetch ако в картата липсва RAM/SSD/екран - отваря страницата на продукта
 */
public record ShopDefinition(String code, String name, String startUrl, String linkRegex,
                             int maxPages, boolean deepFetch) {
}

package bg.laptops.tracker.config;

/** Невалидна настройка (напр. нечислова стойност или MAX_PRICE по-малка от MIN_PRICE). */
public class ConfigException extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    public ConfigException(String message) {
        super(message);
    }
}

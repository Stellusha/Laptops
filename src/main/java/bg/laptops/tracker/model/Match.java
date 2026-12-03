package bg.laptops.tracker.model;

/** Резултат от проверка на една характеристика спрямо критериите (три състояния). */
public enum Match {
    YES, NO, UNKNOWN;

    public static Match of(boolean value) {
        return value ? YES : NO;
    }
}

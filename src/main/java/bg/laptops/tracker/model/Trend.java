package bg.laptops.tracker.model;

/** Посока на промяна на цената спрямо началото на периода. */
public enum Trend {
    NEW("нов"), UP("поскъпва"), DOWN("поевтинява"), SAME("без промяна");

    private final String label;

    Trend(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}

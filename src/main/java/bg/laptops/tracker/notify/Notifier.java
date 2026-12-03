package bg.laptops.tracker.notify;

import bg.laptops.tracker.model.PriceEvent;

/** Получател на събития по цени (Observer). Може да се добавят нови канали без промяна на останалия код. */
public interface Notifier {
    void onEvent(PriceEvent event);
}

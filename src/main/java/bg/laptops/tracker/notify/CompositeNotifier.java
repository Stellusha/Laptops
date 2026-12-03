package bg.laptops.tracker.notify;

import bg.laptops.tracker.model.PriceEvent;
import bg.laptops.tracker.util.Log;

import java.util.List;

/** Изпраща всяко събитие към няколко канала; грешка в един канал не спира останалите. */
public class CompositeNotifier implements Notifier {
    private final List<Notifier> delegates;

    public CompositeNotifier(List<Notifier> delegates) {
        this.delegates = List.copyOf(delegates);
    }

    @Override
    public void onEvent(PriceEvent event) {
        for (Notifier n : delegates) {
            try {
                n.onEvent(event);
            } catch (RuntimeException e) {
                Log.warn("Известяването през %s не успя: %s", n.getClass().getSimpleName(), e.getMessage());
            }
        }
    }
}

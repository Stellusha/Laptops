package bg.laptops.tracker.notify;

import bg.laptops.tracker.model.PriceEvent;

/** Изписва събитията в конзолата / логовете на контейнера. */
public class ConsoleNotifier implements Notifier {
    @Override
    public void onEvent(PriceEvent event) {
        System.out.println(event.message());
    }
}

package bg.laptops.tracker.service;

import bg.laptops.tracker.util.Log;

import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Пуска задача всеки ден в зададен час (по часовата зона на потребителя). */
public class DailyScheduler implements AutoCloseable {

    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "daily-scheduler");
        t.setDaemon(true);
        return t;
    });
    private final Runnable job;
    private final LocalTime at;
    private final ZoneId zone;

    public DailyScheduler(Runnable job, LocalTime at, ZoneId zone) {
        this.job = job;
        this.at = at;
        this.zone = zone;
    }

    public void start() {
        scheduleNext();
    }

    static Duration delayUntilNext(ZonedDateTime now, LocalTime at) {
        ZonedDateTime next = now.with(at);
        if (!next.isAfter(now)) {
            next = next.plusDays(1);
        }
        return Duration.between(now, next);
    }

    private void scheduleNext() {
        ZonedDateTime now = ZonedDateTime.now(zone);
        Duration delay = delayUntilNext(now, at);
        Log.info("Следващо автоматично пускане: %s (след %d мин.)", now.plus(delay).toLocalDateTime(), delay.toMinutes());
        executor.schedule(() -> {
            try {
                job.run();
            } catch (RuntimeException e) {
                Log.error("Планираната задача се провали: %s", e.getMessage());
            } finally {
                scheduleNext();
            }
        }, delay.toMillis(), TimeUnit.MILLISECONDS);
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }
}

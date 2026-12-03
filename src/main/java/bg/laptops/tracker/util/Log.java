package bg.laptops.tracker.util;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/** Минимален логер към стандартния изход (без външни зависимости). */
public final class Log {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private Log() {
    }

    public static void info(String format, Object... args) {
        print("INFO ", format, args);
    }

    public static void warn(String format, Object... args) {
        print("WARN ", format, args);
    }

    public static void error(String format, Object... args) {
        print("ERROR", format, args);
    }

    private static void print(String level, String format, Object... args) {
        String msg = args.length == 0 ? format : String.format(format, args);
        System.out.println(LocalTime.now().format(TIME) + " " + level + " " + msg);
    }
}

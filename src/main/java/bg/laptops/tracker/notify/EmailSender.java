package bg.laptops.tracker.notify;

/** Изпраща имейл с текстова и HTML версия. */
public interface EmailSender {
    /** Връща true при успех. */
    boolean send(String subject, String text, String html);
}

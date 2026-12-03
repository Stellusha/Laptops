package bg.laptops.tracker.repository;

/** Грешка при работа с базата данни (непроверено изключение, за да не замърсява интерфейсите). */
public class RepositoryException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public RepositoryException(String operation, Throwable cause) {
        super("Грешка в базата данни при " + operation + ": " + cause.getMessage(), cause);
    }
}

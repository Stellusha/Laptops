package bg.laptops.tracker.notify;

import bg.laptops.tracker.util.Log;
import jakarta.mail.Authenticator;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.PasswordAuthentication;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;

import java.util.Properties;

/** SMTP изпращане (Gmail: порт 465 + парола за приложение). */
public class SmtpEmailSender implements EmailSender {

    private final String host;
    private final int port;
    private final String user;
    private final String password;
    private final String to;

    public SmtpEmailSender(String host, int port, String user, String password, String to) {
        this.host = host;
        this.port = port;
        this.user = user;
        this.password = password;
        this.to = to;
    }

    @Override
    public boolean send(String subject, String text, String html) {
        Properties props = new Properties();
        props.put("mail.smtp.host", host);
        props.put("mail.smtp.port", String.valueOf(port));
        props.put("mail.smtp.auth", "true");
        props.put(port == 465 ? "mail.smtp.ssl.enable" : "mail.smtp.starttls.enable", "true");
        Session session = Session.getInstance(props, new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication(user, password);
            }
        });
        try {
            MimeMessage message = new MimeMessage(session);
            message.setFrom(new InternetAddress(user));
            message.setRecipients(Message.RecipientType.TO, InternetAddress.parse(to));
            message.setSubject(subject, "UTF-8");

            MimeBodyPart plain = new MimeBodyPart();
            plain.setText(text, "UTF-8");
            MimeBodyPart rich = new MimeBodyPart();
            rich.setContent(html, "text/html; charset=UTF-8");
            MimeMultipart alternative = new MimeMultipart("alternative");
            alternative.addBodyPart(plain);
            alternative.addBodyPart(rich);
            message.setContent(alternative);

            Transport.send(message);
            Log.info("Отчетът е изпратен до %s", to);
            return true;
        } catch (MessagingException e) {
            Log.error("Грешка при изпращане на имейл: %s", e.getMessage());
            return false;
        }
    }
}

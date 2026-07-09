package com.key.notificationservice.service;

import com.key.notificationservice.config.NotificationProperties;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationService {

    private final JavaMailSender mailSender;
    private final NotificationProperties properties;

    /**
     * Sends a plain-text email to the specified recipient. When mail is disabled in
     * configuration, logs the body and returns without sending. On send failure,
     * logs the error and writes the full email content to the log as a fallback.
     *
     * <pre>
     * sendEmail(to, subject, body)
     *       |
     *       v
     * log.info("Email notification...")
     *       |
     *       v
     * properties.isEnabled()?
     *       |
     *       +.... false ....> log body .... return
     *       |
     *       v
     * mailSender.createMimeMessage()
     *       |
     *       v
     * MimeMessageHelper (from, to, subject, text)
     *       |
     *       v
     * mailSender.send(message)
     *       |
     *       +.... success ....> log "Email sent"
     *       |
     *       +.... exception ....> log error .... log fallback email block
     * </pre>
     *
     * @param to the recipient email address
     * @param subject the email subject line
     * @param body the plain-text email body
     */
    public void sendEmail(String to, String subject, String body) {
        log.info("Email notification -> to={}, subject={}", to, subject);
        if (!properties.isEnabled()) {
            log.info("Mail disabled. Body: {}", body);
            return;
        }

        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
            helper.setFrom(properties.getFrom());
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(body, false);
            mailSender.send(message);
            log.info("Email sent to {}", to);
        } catch (Exception ex) {
            log.error("Failed to send email to {}: {}", to, ex.getMessage());
            log.info("========== EMAIL (FALLBACK LOG) ==========");
            log.info("To: {}", to);
            log.info("Subject: {}", subject);
            log.info("Body: {}", body);
            log.info("===========================================");
        }
    }

    /**
     * Sends a notification email to the configured customer address by delegating
     * to {@link #sendEmail(String, String, String)} with the customer recipient
     * from {@link NotificationProperties#getCustomerTo()}.
     *
     * <pre>
     * notifyCustomer(actionSubject, body)
     *       |
     *       v
     * properties.getCustomerTo()
     *       |
     *       v
     * sendEmail(customerTo, actionSubject, body)
     * </pre>
     *
     * @param actionSubject the subject line describing the action or event
     * @param body the plain-text notification body
     */
    public void notifyCustomer(String actionSubject, String body) {
        sendEmail(properties.getCustomerTo(), actionSubject, body);
    }

    /**
     * Sends a notification email to the configured admin address with an {@code [Admin]}
     * prefix on the subject line, by delegating to {@link #sendEmail(String, String, String)}.
     *
     * <pre>
     * notifyAdmin(actionSubject, body)
     *       |
     *       v
     * properties.getAdminTo()
     *       |
     *       v
     * prefix subject: "[Admin] " + actionSubject
     *       |
     *       v
     * sendEmail(adminTo, prefixedSubject, body)
     * </pre>
     *
     * @param actionSubject the subject line describing the action or event
     * @param body the plain-text notification body
     */
    public void notifyAdmin(String actionSubject, String body) {
        sendEmail(properties.getAdminTo(), "[Admin] " + actionSubject, body);
    }

    /**
     * Sends the same notification to both the configured customer and admin recipients
     * by invoking {@link #notifyCustomer(String, String)} followed by
     * {@link #notifyAdmin(String, String)} sequentially.
     *
     * <pre>
     * notifyCustomerAndAdmin(actionSubject, body)
     *       |
     *       v
     * notifyCustomer(actionSubject, body)
     *       |
     *       v
     * notifyAdmin(actionSubject, body)
     * </pre>
     *
     * @param actionSubject the subject line describing the action or event
     * @param body the plain-text notification body shared by both recipients
     */
    public void notifyCustomerAndAdmin(String actionSubject, String body) {
        notifyCustomer(actionSubject, body);
        notifyAdmin(actionSubject, body);
    }

    /**
     * Logs an SMS notification request. This is a stub implementation that records
     * the target phone number and message content without dispatching to an SMS gateway.
     *
     * <pre>
     * sendSms(phoneNumber, message)
     *       |
     *       v
     * log.info("SMS notification -> to=..., message=...")
     *       |
     *       v
     * (no external SMS dispatch)
     * </pre>
     *
     * @param phoneNumber the recipient phone number
     * @param message the SMS message text
     */
    public void sendSms(String phoneNumber, String message) {
        log.info("SMS notification -> to={}, message={}", phoneNumber, message);
    }
}

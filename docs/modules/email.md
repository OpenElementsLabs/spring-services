# Email

`spring-services-email` sends plain-text emails over SMTP. It adds an `EmailService` on top of Spring
Boot's mail support, with a fixed sender address for your whole application and a shortcut for
mailing a [user](../core/users.md).

## Quick start

### 1. Add the module

```xml
<dependency>
    <groupId>com.open-elements</groupId>
    <artifactId>spring-services-email</artifactId>
</dependency>
```

The version comes from the BOM; see [Installation](../getting-started/installation.md).
`spring-services-all` already includes this module.

### 2. Configure the mail server and the sender

=== "application.properties"

    ```properties
    # The mail server: standard Spring Boot properties
    spring.mail.host=smtp.example.com
    spring.mail.port=587
    spring.mail.username=${SMTP_USERNAME}
    spring.mail.password=${SMTP_PASSWORD}
    spring.mail.properties.mail.smtp.auth=true
    spring.mail.properties.mail.smtp.starttls.enable=true

    # The sender: properties of this module
    open-elements.email.from=no-reply@example.com
    open-elements.email.from-name=Example App
    ```

=== "application.yaml"

    ```yaml
    spring:
        mail:
        host: smtp.example.com
        port: 587
        username: ${SMTP_USERNAME}
        password: ${SMTP_PASSWORD}
        properties:
            mail.smtp.auth: true
            mail.smtp.starttls.enable: true

    open-elements:
      email:
        from: no-reply@example.com
        from-name: Example App
    ```

### 3. Send an email

```java
@Service
public class InvitationMailer {

    private final EmailService email;

    public InvitationMailer(EmailService email) {
        this.email = email;
    }

    public void invite(String address, String link) {
        email.sendEmail(address, "You have been invited",
                "Hello,\n\nfollow this link to join: " + link + "\n");
    }

    public void exportReady(UserEntity user, String downloadUrl) {
        email.sendEmail(user, "Your export is ready", "Download it here: " + downloadUrl); // (1)!
    }
}
```

1. Sends to the email address stored for the user.

## How it works

`EmailService` builds a message from your arguments and the configured sender, hands it to Spring's
`JavaMailSender` and waits until the mail server accepts or rejects it.

The module never stops the application from starting. If something is missing, sending fails instead:

| Missing                    | At startup          | When you send    |
| -------------------------- | ------------------- | ---------------- |
| `spring.mail.host`         | A warning is logged | `EmailException` |
| `open-elements.email.from` | Nothing             | `EmailException` |

This lets you leave mail unconfigured in development. In production, send a test email after each
deployment that changes these settings.

## Configuration

| Property                        | Default                    | Description                                                                 |
| ------------------------------- | -------------------------- | --------------------------------------------------------------------------- |
| `open-elements.email.from`      | none, **required** to send | Sender address                                                              |
| `open-elements.email.from-name` | none                       | Sender name. When set, recipients see `Example App <no-reply@example.com>`. |

Everything about the mail server uses Spring Boot's own `spring.mail.*` properties; see the
[Spring Boot reference](https://docs.spring.io/spring-boot/reference/io/email.html).

## API reference

### `EmailService`

Package: `com.openelements.spring.base.services.email`

| Method                                                    | Description                         |
| --------------------------------------------------------- | ----------------------------------- |
| `sendEmail(String to, String subject, String body)`       | Sends to an address.                |
| `sendEmail(UserEntity user, String subject, String body)` | Sends to the user's stored address. |

| Exception                    | When                                                                                                                                                   |
| ---------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `EmailException` (unchecked) | Mail isn't configured, the sender is missing, or the mail server rejects the message. In the last case, `getCause()` returns Spring's `MailException`. |
| `IllegalArgumentException`   | The user has no email address                                                                                                                          |
| `NullPointerException`       | An argument is `null`                                                                                                                                  |

## Caveats

**Set timeouts for production**: Jakarta Mail waits **forever** by default if the mail server doesn't
answer, and the calling thread waits with it. Set limits in milliseconds:

```properties
spring.mail.properties.mail.smtp.connectiontimeout=5000
spring.mail.properties.mail.smtp.timeout=5000
spring.mail.properties.mail.smtp.writetimeout=5000
```

**Plain text only**: No HTML, attachments, CC, BCC or templates. For those, inject Spring's
`JavaMailSender` directly; it uses the same `spring.mail.*` settings.

**Sending blocks and isn't retried**: The call takes as long as the mail server does, and a failed email
isn't sent again. Send from a background thread if response time matters.

**Users may have no address**: `email` is optional for [users](../core/users.md). Check
`user.getEmail()` before sending, or handle `IllegalArgumentException`.

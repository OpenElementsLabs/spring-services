# Email

`spring-services-email` sends plain-text emails over SMTP. It provides an `EmailService` bean, a thin
wrapper around Spring's `JavaMailSender`, with a configurable sender address and display name. SMTP
connection settings use Spring Boot's standard `spring.mail.*` properties.

## Installation

Add the module next to `spring-services-core`. The version is managed by the BOM (see
[Installation](../getting-started/installation.md)):

```xml
<dependency>
    <groupId>com.open-elements</groupId>
    <artifactId>spring-services-email</artifactId>
</dependency>
```

The module pulls in `spring-boot-starter-mail`. If you depend on `spring-services-all`, the email
module is already included.

## Activation

The auto-configuration `EmailAutoConfiguration` activates as soon as the module is on the classpath.
It is guarded by `@ConditionalOnClass(jakarta.mail.internet.MimeMessage.class)`, so it stays inert if
the mail library has been excluded. There is no `enabled` flag.

Whether mail can actually be sent depends on Spring Boot's mail auto-configuration:

| Configuration                 | Result                                                                                                                                                                                  |
|-------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `spring.mail.host` set        | Spring Boot creates a `JavaMailSender` and `EmailService` sends mail.                                                                                                                   |
| `spring.mail.host` not set    | The application still starts. `EmailService` is registered, no `JavaMailSender` exists, a `WARN` is logged at startup, and every `sendEmail` call throws `EmailException`.           |

The sender address `open-elements.email.from` is not checked at startup. If it is missing, the
application starts normally and every `sendEmail` call throws `EmailException`.

## Configuration

Library properties:

| Property                       | Default | Description                                                                                      |
|--------------------------------|---------|--------------------------------------------------------------------------------------------------|
| `open-elements.email.from`     | none    | Sender address used as `From`. Required for sending.                                             |
| `open-elements.email.from-name`| none    | Optional display name. When set, `From` becomes `Display Name <address>`; blank values are ignored. |

SMTP settings are Spring Boot's own `spring.mail.*` properties, for example:

```properties
spring.mail.host=smtp.example.com
spring.mail.port=587
spring.mail.username=${SMTP_USERNAME}
spring.mail.password=${SMTP_PASSWORD}
spring.mail.properties.mail.smtp.auth=true
spring.mail.properties.mail.smtp.starttls.enable=true

open-elements.email.from=no-reply@example.com
open-elements.email.from-name=Example App
```

SMTP credentials are secrets. Supply them through environment variables or your secret manager and
never commit them. See [Configuration](../getting-started/configuration.md) for how properties are
supplied in general.

## Usage

Inject `EmailService` and send to an address:

```java
import com.openelements.spring.base.services.email.EmailService;
import org.springframework.stereotype.Component;

@Component
public class InvitationMailer {

    private final EmailService emailService;

    public InvitationMailer(final EmailService emailService) {
        this.emailService = emailService;
    }

    public void sendInvitation(final String address, final String link) {
        emailService.sendEmail(
                address,
                "You have been invited",
                "Hello,\n\nfollow this link to join: " + link + "\n");
    }
}
```

To mail a user managed by the library, pass the `UserEntity`; the stored email address is used as
recipient:

```java
import com.openelements.spring.base.services.user.UserEntity;

emailService.sendEmail(user, "Your export is ready", "Download it here: " + downloadUrl);
```

## Errors and caveats

`sendEmail` throws:

| Exception                  | When                                                                                         |
|----------------------------|----------------------------------------------------------------------------------------------|
| `NullPointerException`     | Any argument is `null`.                                                                      |
| `IllegalArgumentException` | `sendEmail(UserEntity, …)` with a user whose email is `null` or blank. Nothing is sent.      |
| `EmailException`           | No `JavaMailSender` exists (`spring.mail.host` not set).                                     |
| `EmailException`           | `open-elements.email.from` is missing or blank.                                              |
| `EmailException`           | SMTP delivery fails; the Spring `MailException` is set as the cause.                         |

`EmailException` is an unchecked exception.

Further points to keep in mind:

- Plain text only: no HTML, attachments, CC/BCC or templating.
- The call is synchronous and blocks until the SMTP server accepts or rejects the message.
- There are no retries. A failed message is not queued or resent.
- The library sets no SMTP timeouts. Jakarta Mail waits indefinitely by default, so configure
  `spring.mail.properties.mail.smtp.connectiontimeout`, `…timeout` and `…writetimeout` (in
  milliseconds) for production.

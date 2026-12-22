# Translation

`TranslationService` translates a text into English or German by calling an OpenAI-compatible chat
completions API. It is registered as soon as `spring-services-core` is on the classpath and stays
inactive until it is configured.

## Configuration

All three properties must be set; if any is blank, the service is unconfigured and logs a warning
at startup.

| Property              | Default   | Description                                                                               |
| --------------------- | --------- | ----------------------------------------------------------------------------------------- |
| `translation.api-url` | _(empty)_ | Base URL of the OpenAI-compatible API. The service posts to `<api-url>/chat/completions`. |
| `translation.api-key` | _(empty)_ | Bearer token sent in the `Authorization` header.                                          |
| `translation.model`   | _(empty)_ | Model identifier sent in the request.                                                     |

As environment variables these are `TRANSLATION_API_URL`, `TRANSLATION_API_KEY` and
`TRANSLATION_MODEL`. Keep the API key out of version control.

```yaml
translation:
  api-url: https://api.openai.com/v1
  api-key: ${TRANSLATION_API_KEY}
  model: gpt-4o-mini
```

## Usage

```java
@RestController
@RequestMapping("/api/translate")
public class TranslateController {

  private final TranslationService translationService;

  public TranslateController(TranslationService translationService) {
    this.translationService = translationService;
  }

  @GetMapping("/settings")
  public Map<String, Boolean> settings() {
    return Map.of("enabled", translationService.isConfigured());
  }

  @PostMapping
  public String translate(@RequestParam Language target, @RequestBody String text) {
    return translationService.translate(text, target);
  }
}
```

| Member                                           | Behaviour                                                                                   |
| ------------------------------------------------ | ------------------------------------------------------------------------------------------- |
| `boolean isConfigured()`                         | `true` if all three properties are set. Use it to decide whether to show translate buttons. |
| `String translate(String text, Language target)` | Returns the translated text.                                                                |
| `Language`                                       | Enum with `EN` and `DE`. `getLangName()` returns `English` / `German`.                      |

`translate` sends a system prompt asking the model to return only the translated text, and returns
the content of the first choice.

## Errors

`translate` throws `ResponseStatusException`:

| Status                    | Cause                                                                          |
| ------------------------- | ------------------------------------------------------------------------------ |
| `503 Service Unavailable` | The service is not configured.                                                 |
| `502 Bad Gateway`         | The upstream call failed, or the response has no `choices[0].message.content`. |

## Caveats

- The library ships no translation endpoint; the controller above is an example for your
    application. Protect it: every call costs tokens at your provider.
- The text is sent to the configured provider as is. Check that this is acceptable for the data
    you translate.
- No timeout is configured on the HTTP client, and there is no retry or caching.
- Only English and German are supported.

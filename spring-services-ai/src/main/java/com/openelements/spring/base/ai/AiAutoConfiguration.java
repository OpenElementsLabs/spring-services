package com.openelements.spring.base.ai;

import com.openelements.spring.base.services.ai.AiProperties;
import com.openelements.spring.base.services.ai.AiService;
import com.openelements.spring.base.services.translation.TranslationConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.model.chat.client.autoconfigure.ChatClientAutoConfiguration;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

/**
 * Auto-configuration of the {@code spring-services-ai} module: registers {@link AiService} and the
 * translation feature ({@link TranslationConfig}).
 *
 * <p>Runs after Spring AI's {@link ChatClientAutoConfiguration} so it can see whether a {@link
 * ChatModel} exists. Without one the service is registered anyway and reports itself as
 * unavailable, so applications start without any LLM configuration ({@link
 * AiEnvironmentPostProcessor} keeps Spring AI from failing the start-up in that case).
 */
@AutoConfiguration(after = ChatClientAutoConfiguration.class)
@ConditionalOnClass(ChatClient.class)
@EnableConfigurationProperties(AiProperties.class)
@Import(TranslationConfig.class)
public class AiAutoConfiguration {

  private static final Logger LOG = LoggerFactory.getLogger(AiAutoConfiguration.class);

  /** Creates the auto-configuration. */
  public AiAutoConfiguration() {}

  /**
   * The generic AI service.
   *
   * @param chatModel Spring AI's chat model, absent if none is configured
   * @param chatClientBuilder Spring AI's builder; its bean is always defined, but can only be created
   *     with a chat model
   * @param properties the module configuration
   * @return the service
   */
  @Bean
  @ConditionalOnMissingBean
  public AiService aiService(
      final ObjectProvider<ChatModel> chatModel,
      final ObjectProvider<ChatClient.Builder> chatClientBuilder,
      final AiProperties properties) {
    if (chatModel.getIfAvailable() == null) {
      LOG.warn(
          "AI is not configured: set spring.ai.openai.base-url and/or spring.ai.openai.api-key "
              + "to enable AiService and translations");
      return new AiService(null, properties);
    }
    return new AiService(chatClientBuilder.getObject().build(), properties);
  }
}

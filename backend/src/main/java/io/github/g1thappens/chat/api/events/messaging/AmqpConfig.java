package io.github.g1thappens.chat.api.events.messaging;

import io.github.g1thappens.chat.service.WebhookDispatcher;
import io.github.g1thappens.chat.service.WebhookProperties;
import java.util.List;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.ImmediateRequeueAmqpException;
import org.springframework.amqp.listener.ConditionalRejectingErrorHandler;
import org.springframework.amqp.rabbit.config.ContainerCustomizer;
import org.springframework.amqp.rabbit.config.RetryInterceptorBuilder;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConversionException;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.boot.rabbitmq.autoconfigure.RabbitListenerRetrySettingsCustomizer;
import org.springframework.boot.rabbitmq.autoconfigure.SimpleRabbitListenerContainerFactoryConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.util.MimeType;
import tools.jackson.databind.json.JsonMapper;

/**
 * How events are consumed: as CloudEvents, retried with backoff and finally moved to a dead letter
 * queue, with each failure logged exactly once.
 */
@Configuration(proxyBeanMethods = false)
class AmqpConfig {

  static final String WEBHOOK_LISTENER_FACTORY = "webhookListenerContainerFactory";

  /**
   * Reads the CloudEvents of all listeners with the application's JSON settings: unknown attributes
   * and data fields are ignored, since new ones only ever get added. The listener's parameter type
   * decides what an event becomes, never a type header of the message.
   */
  @Bean
  MessageConverter cloudEventConverter(JsonMapper jsonMapper) {
    var converter = new JacksonJsonMessageConverter(jsonMapper);
    converter.setSupportedContentType(MimeType.valueOf(CloudEvent.CONTENT_TYPE));
    return converter;
  }

  /** An event that can't be read stays unreadable, so it's moved right away, without retries. */
  @Bean
  RabbitListenerRetrySettingsCustomizer noRetryOfUnreadableEvents() {
    return settings -> settings.setExceptionExcludes(List.of(MessageConversionException.class));
  }

  /**
   * Leaves logging a failed event to the recoverer that gave it up or handed it back. Spring AMQP
   * would log each one again with a stack trace, even when receivers just kept failing; failures
   * that no recoverer handled are still logged.
   */
  @Bean
  ContainerCustomizer<SimpleMessageListenerContainer> loggingByRecoverers() {
    var errorHandler =
        new ConditionalRejectingErrorHandler() {
          @Override
          protected void log(Throwable failure) {
            if (!handledByRecoverer(failure)) {
              super.log(failure);
            }
          }
        };
    return container -> container.setErrorHandler(errorHandler);
  }

  /**
   * The recoverers end with one of these exceptions. Spring AMQP's own check would miss them, since
   * they come as the outermost exception, not as a cause.
   */
  private static boolean handledByRecoverer(Throwable failure) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof AmqpRejectAndDontRequeueException
          || cause instanceof ImmediateRequeueAmqpException) {
        return true;
      }
    }
    return false;
  }

  /**
   * The container of the webhooks, otherwise with Boot's defaults:
   *
   * <ul>
   *   <li>An event with pending deliveries is delivered again with exponential backoff and jitter,
   *       up to {@code maxAttempts} times; then {@link WebhookRecoverer} gives it up.
   *   <li>The retries block their consumer, so each consumer takes one event at a time while the
   *       others go on with the following events.
   * </ul>
   */
  @Bean(WEBHOOK_LISTENER_FACTORY)
  SimpleRabbitListenerContainerFactory webhookListenerContainerFactory(
      SimpleRabbitListenerContainerFactoryConfigurer configurer,
      ConnectionFactory connectionFactory,
      ContainerCustomizer<SimpleMessageListenerContainer> loggingByRecoverers,
      WebhookProperties properties,
      WebhookDispatcher dispatcher,
      DeadLetterRecoverer deadLetters) {
    var factory = new SimpleRabbitListenerContainerFactory();
    configurer.configure(factory, connectionFactory);
    factory.setConcurrentConsumers(properties.listenerConcurrency());
    factory.setPrefetchCount(1);
    var retries =
        RetryPolicy.builder()
            .maxRetries(properties.maxAttempts() - 1)
            .delay(properties.initialBackoff())
            .multiplier(2)
            .maxDelay(properties.maxBackoff())
            .jitter(
                properties.initialBackoff().dividedBy(2)) // grows with the delay, up to half of it
            .excludes(MessageConversionException.class)
            .build();
    factory.setAdviceChain(
        RetryInterceptorBuilder.stateless()
            .retryPolicy(retries)
            .recoverer(new WebhookRecoverer(dispatcher, deadLetters))
            .build());
    factory.setContainerCustomizer(loggingByRecoverers);
    return factory;
  }
}

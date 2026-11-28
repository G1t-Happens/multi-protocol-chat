package io.github.g1thappens.chat.api.events.messaging;

import io.github.g1thappens.chat.service.WebhookDispatcher;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.Webhook;
import io.swagger.v3.oas.annotations.Webhooks;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * Delivers every posted message to the webhooks of its room. Runs on its own container factory (see
 * {@link AmqpConfig}): an event with pending deliveries is delivered again after a backoff, and
 * {@link WebhookRecoverer} gives it up after the last attempt.
 *
 * <p>What a webhook receives is in the {@code webhooks} section of the OpenAPI document.
 */
@Component
@Webhooks(
    @Webhook(
        name = "messagePosted",
        operation =
            @Operation(
                method = "post",
                summary = "A message was posted to the room of the webhook",
                description =
                    """
                    Every active webhook of a room receives each message posted after its \
                    registration, as a CloudEvent in structured mode, signed after Standard \
                    Webhooks: webhook-signature is "v1," followed by the Base64-encoded \
                    HMAC-SHA256 of "{webhook-id}.{webhook-timestamp}.{body}", keyed with the \
                    Base64-decoded part of the secret after "whsec_".\
                    """,
                parameters = {
                  @Parameter(
                      in = ParameterIn.HEADER,
                      name = "webhook-id",
                      required = true,
                      description = "ID of the delivery, the same in every attempt"),
                  @Parameter(
                      in = ParameterIn.HEADER,
                      name = "webhook-timestamp",
                      required = true,
                      description = "Time of the attempt in Unix seconds"),
                  @Parameter(
                      in = ParameterIn.HEADER,
                      name = "webhook-signature",
                      required = true,
                      description = "One or more signatures, separated by spaces")
                },
                requestBody =
                    @RequestBody(
                        required = true,
                        content =
                            @Content(
                                mediaType = CloudEvent.CONTENT_TYPE,
                                schema = @Schema(implementation = CloudEvent.class))),
                responses = {
                  @ApiResponse(responseCode = "2XX", description = "The event was accepted"),
                  @ApiResponse(
                      responseCode = "default",
                      description =
                          """
                          Not accepted. 408, 429 and 5xx are attempted again with backoff, as \
                          are timeouts, up to six attempts within about a minute; 410 Gone \
                          deactivates the webhook; any other answer fails the delivery. After \
                          five failed deliveries in a row, the webhook deactivates itself.\
                          """)
                })))
class WebhookListener {

  private final WebhookDispatcher dispatcher;
  private final Counter delivered;

  WebhookListener(WebhookDispatcher dispatcher, MeterRegistry meterRegistry) {
    this.dispatcher = dispatcher;
    this.delivered = ConsumedEvents.counter(meterRegistry, AmqpTopology.WEBHOOKS_QUEUE, "success");
  }

  /** Forwards the event byte for byte, so the signature covers what was published. */
  @RabbitListener(
      id = AmqpTopology.WEBHOOKS_QUEUE, // names the listener in metrics, see StatsListener
      queues = AmqpTopology.WEBHOOKS_QUEUE,
      containerFactory = AmqpConfig.WEBHOOK_LISTENER_FACTORY)
  void onMessagePosted(CloudEvent event, Message message) {
    dispatcher.deliver(
        event.id(),
        event.data().roomId(),
        event.time(),
        CloudEvent.CONTENT_TYPE,
        message.getBody());
    delivered.increment();
  }
}

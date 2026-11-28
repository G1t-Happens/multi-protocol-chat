package io.github.g1thappens.chat.api.events.webhooks;

import io.github.g1thappens.chat.service.IncomingHookService;
import io.github.g1thappens.chat.service.model.Limits;
import io.github.g1thappens.chat.service.model.WebhookHeaders;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Receives the messages that external senders like bots post through an incoming hook. Instead of
 * an access token, the sender signs each request after Standard Webhooks with the hook's secret.
 */
@RestController
@Tag(name = "Incoming hooks")
class IncomingMessageController {

  private final IncomingHookService hooks;
  private final int maxBodyBytes;

  /**
   * Takes over the size limit of JSON bodies. The signature covers the raw bytes, so this body is
   * read as bytes, which no JSON limit protects.
   *
   * @param maxBodyBytes the limit of every JSON body
   */
  IncomingMessageController(
      IncomingHookService hooks,
      @Value("${spring.jackson.factory.constraints.read.max-document-length}") int maxBodyBytes) {
    this.hooks = hooks;
    this.maxBodyBytes = maxBodyBytes;
  }

  @PostMapping(
      path = "/api/v1/incoming-hooks/{hookId}",
      consumes = MediaType.APPLICATION_JSON_VALUE)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @SecurityRequirements
  @Operation(
      summary = "Post a message through an incoming hook",
      description =
          """
          Signed after Standard Webhooks with the secret of the hook instead of an access token: \
          webhook-signature is "v1," followed by the Base64-encoded HMAC-SHA256 of \
          "{webhook-id}.{webhook-timestamp}.{body}", keyed with the Base64-decoded part of the \
          secret after "whsec_". The message appears in the name of the creator of the hook. A \
          repeated request with the same webhook-id stores no second message.\
          """,
      // here and not at the parameter, which springdoc skips as a raw stream
      requestBody =
          @io.swagger.v3.oas.annotations.parameters.RequestBody(
              required = true,
              content =
                  @Content(
                      mediaType = MediaType.APPLICATION_JSON_VALUE,
                      schema = @Schema(implementation = IncomingMessage.class))))
  @ApiResponse(responseCode = "204", description = "The message is stored, or was before")
  @ApiResponse(
      responseCode = "401",
      description = "The signature is missing or wrong, or its timestamp is over five minutes off")
  @ApiResponse(
      responseCode = "409",
      description = "The webhook-id was used before for another text")
  void postMessage(
      @PathVariable UUID hookId,
      @Parameter(
              description =
                  "ID of the message, at most "
                      + Limits.CLIENT_MESSAGE_ID_MAX
                      + " characters, the same in a retry")
          @RequestHeader(name = "webhook-id", required = false)
          @Nullable String webhookId,
      @Parameter(description = "Time of the request in Unix seconds")
          @RequestHeader(name = "webhook-timestamp", required = false)
          @Nullable String timestamp,
      @Parameter(description = "One or more signatures, separated by spaces")
          @RequestHeader(name = "webhook-signature", required = false)
          @Nullable String signature,
      InputStream body) {
    hooks.receive(hookId, new WebhookHeaders(webhookId, timestamp, signature), read(body));
  }

  /** Reads the raw body, but never more than the limit of JSON bodies. */
  private byte[] read(InputStream body) {
    try {
      var bytes = body.readNBytes(maxBodyBytes + 1);
      if (bytes.length > maxBodyBytes) {
        throw new ResponseStatusException(
            HttpStatus.CONTENT_TOO_LARGE, "Request body exceeds the size limits");
      }
      return bytes;
    } catch (IOException aborted) { // client went away while sending
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "Request body could not be read", aborted);
    }
  }

  /** The body of a request; the service reads it once the signature is checked. */
  record IncomingMessage(
      @Schema(description = "Text of 1 to " + Limits.MESSAGE_TEXT_MAX + " characters")
          String text) {}
}

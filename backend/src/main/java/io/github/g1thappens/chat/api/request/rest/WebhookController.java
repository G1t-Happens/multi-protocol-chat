package io.github.g1thappens.chat.api.request.rest;

import static io.github.g1thappens.chat.api.request.rest.PageResponse.DEFAULT_LIMIT;

import io.github.g1thappens.chat.api.CurrentUser;
import io.github.g1thappens.chat.service.WebhookService;
import io.github.g1thappens.chat.service.model.CreateWebhook;
import io.github.g1thappens.chat.service.model.Limits;
import io.github.g1thappens.chat.service.model.PageQuery;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.net.URI;
import java.security.Principal;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Outgoing webhooks of a room; what they receive is in the webhooks section of the docs. */
@RestController
@RequestMapping("/api/v1/rooms/{roomId}/webhooks")
@Tag(name = "Webhooks", description = "Outgoing webhooks, managed by the creator of the room")
@ApiResponse(responseCode = "403", description = "Only the creator of the room manages it")
class WebhookController {

  private final WebhookService webhooks;

  WebhookController(WebhookService webhooks) {
    this.webhooks = webhooks;
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(
      summary = "Register a webhook",
      description =
          "Every message posted to the room from now on is posted to the URL, signed with the"
              + " secret of the response, which is shown this once. A room has at most "
              + Limits.WEBHOOKS_PER_ROOM_MAX
              + " webhooks.")
  ResponseEntity<CreatedWebhookResponse> createWebhook(
      @PathVariable UUID roomId,
      @Valid @RequestBody CreateWebhookRequest request,
      Principal principal) {
    var created =
        webhooks.create(CurrentUser.id(principal), roomId, new CreateWebhook(request.url()));
    var location = "/api/v1/rooms/" + roomId + "/webhooks/" + created.webhook().id();
    return ResponseEntity.created(URI.create(location)).body(CreatedWebhookResponse.from(created));
  }

  @GetMapping
  @Operation(summary = "List the webhooks of a room, newest first")
  PageResponse<WebhookResponse> listWebhooks(@PathVariable UUID roomId, Principal principal) {
    return PageResponse.all(
        webhooks.list(CurrentUser.id(principal), roomId), WebhookResponse::from);
  }

  @GetMapping("/{webhookId}")
  @Operation(summary = "Get a webhook")
  WebhookResponse getWebhook(
      @PathVariable UUID roomId, @PathVariable UUID webhookId, Principal principal) {
    return WebhookResponse.from(webhooks.get(CurrentUser.id(principal), roomId, webhookId));
  }

  @DeleteMapping("/{webhookId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "Delete a webhook together with its deliveries")
  void deleteWebhook(@PathVariable UUID roomId, @PathVariable UUID webhookId, Principal principal) {
    webhooks.delete(CurrentUser.id(principal), roomId, webhookId);
  }

  @GetMapping("/{webhookId}/deliveries")
  @Operation(summary = "List the deliveries of a webhook, newest first")
  PageResponse<WebhookDeliveryResponse> listDeliveries(
      @PathVariable UUID roomId,
      @PathVariable UUID webhookId,
      @RequestParam(defaultValue = DEFAULT_LIMIT) @Min(1) @Max(Limits.PAGE_SIZE_MAX) int limit,
      @RequestParam(required = false) @Nullable String cursor,
      Principal principal) {
    var page =
        webhooks.deliveries(
            CurrentUser.id(principal), roomId, webhookId, new PageQuery(limit, cursor));
    return PageResponse.from(page, WebhookDeliveryResponse::from);
  }
}

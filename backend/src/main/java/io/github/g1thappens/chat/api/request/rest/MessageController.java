package io.github.g1thappens.chat.api.request.rest;

import static io.github.g1thappens.chat.api.request.rest.PageResponse.DEFAULT_LIMIT;

import io.github.g1thappens.chat.api.CurrentUser;
import io.github.g1thappens.chat.api.MessageResponse;
import io.github.g1thappens.chat.service.MessageService;
import io.github.g1thappens.chat.service.model.Limits;
import io.github.g1thappens.chat.service.model.PageQuery;
import io.github.g1thappens.chat.service.model.PostMessage;
import io.swagger.v3.oas.annotations.Operation;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/rooms/{roomId}/messages")
@Tag(name = "Messages")
class MessageController {

  private final MessageService messages;

  MessageController(MessageService messages) {
    this.messages = messages;
  }

  @GetMapping
  @Operation(summary = "List the messages of a room, newest first")
  PageResponse<MessageResponse> listMessages(
      @PathVariable UUID roomId,
      @RequestParam(defaultValue = DEFAULT_LIMIT) @Min(1) @Max(Limits.PAGE_SIZE_MAX) int limit,
      @RequestParam(required = false) @Nullable String cursor) {
    return PageResponse.from(
        messages.list(roomId, new PageQuery(limit, cursor)), MessageResponse::from);
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(
      summary = "Send a message",
      description =
          "A retry with the same clientMessageId and text returns the original message again.")
  ResponseEntity<MessageResponse> postMessage(
      @PathVariable UUID roomId,
      @Valid @RequestBody PostMessageRequest request,
      Principal principal) {
    var message =
        messages.post(
            CurrentUser.id(principal),
            new PostMessage(roomId, request.text(), request.clientMessageId()));
    return ResponseEntity.created(
            URI.create("/api/v1/rooms/" + roomId + "/messages/" + message.id()))
        .body(MessageResponse.from(message));
  }

  @GetMapping("/{messageId}")
  @Operation(summary = "Get a message")
  MessageResponse getMessage(@PathVariable UUID roomId, @PathVariable UUID messageId) {
    return MessageResponse.from(messages.get(roomId, messageId));
  }
}

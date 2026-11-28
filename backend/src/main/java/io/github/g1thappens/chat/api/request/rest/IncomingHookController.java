package io.github.g1thappens.chat.api.request.rest;

import io.github.g1thappens.chat.api.CurrentUser;
import io.github.g1thappens.chat.service.IncomingHookService;
import io.github.g1thappens.chat.service.model.Limits;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.net.URI;
import java.security.Principal;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Incoming hooks of a room; their senders post through {@code POST /api/v1/incoming-hooks}. */
@RestController
@RequestMapping("/api/v1/rooms/{roomId}/incoming-hooks")
@Tag(name = "Incoming hooks", description = "Signed messages from external senders, such as bots")
@ApiResponse(responseCode = "403", description = "Only the creator of the room manages it")
class IncomingHookController {

  private final IncomingHookService hooks;

  IncomingHookController(IncomingHookService hooks) {
    this.hooks = hooks;
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(
      summary = "Create an incoming hook",
      description =
          "Its sender posts messages to the URL of the response, signed with the secret, which is"
              + " shown this once. The messages appear in the name of the creator. A room has at"
              + " most "
              + Limits.INCOMING_HOOKS_PER_ROOM_MAX
              + " incoming hooks.")
  ResponseEntity<CreatedIncomingHookResponse> createIncomingHook(
      @PathVariable UUID roomId, Principal principal) {
    var created = hooks.create(CurrentUser.id(principal), roomId);
    var location = "/api/v1/rooms/" + roomId + "/incoming-hooks/" + created.hook().id();
    return ResponseEntity.created(URI.create(location))
        .body(CreatedIncomingHookResponse.from(created));
  }

  @GetMapping
  @Operation(summary = "List the incoming hooks of a room, newest first")
  PageResponse<IncomingHookResponse> listIncomingHooks(
      @PathVariable UUID roomId, Principal principal) {
    return PageResponse.all(
        hooks.list(CurrentUser.id(principal), roomId), IncomingHookResponse::from);
  }

  @GetMapping("/{hookId}")
  @Operation(summary = "Get an incoming hook")
  IncomingHookResponse getIncomingHook(
      @PathVariable UUID roomId, @PathVariable UUID hookId, Principal principal) {
    return IncomingHookResponse.from(hooks.get(CurrentUser.id(principal), roomId, hookId));
  }

  @DeleteMapping("/{hookId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "Delete an incoming hook; its sender can post no more")
  void deleteIncomingHook(
      @PathVariable UUID roomId, @PathVariable UUID hookId, Principal principal) {
    hooks.delete(CurrentUser.id(principal), roomId, hookId);
  }
}

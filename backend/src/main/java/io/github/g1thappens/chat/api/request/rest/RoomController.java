package io.github.g1thappens.chat.api.request.rest;

import static io.github.g1thappens.chat.api.request.rest.PageResponse.DEFAULT_LIMIT;

import io.github.g1thappens.chat.api.CurrentUser;
import io.github.g1thappens.chat.service.RoomService;
import io.github.g1thappens.chat.service.RoomStatsService;
import io.github.g1thappens.chat.service.model.CreateRoom;
import io.github.g1thappens.chat.service.model.Limits;
import io.github.g1thappens.chat.service.model.PageQuery;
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
@RequestMapping("/api/v1/rooms")
@Tag(name = "Rooms")
class RoomController {

  private final RoomService rooms;
  private final RoomStatsService stats;

  RoomController(RoomService rooms, RoomStatsService stats) {
    this.rooms = rooms;
    this.stats = stats;
  }

  @GetMapping
  @Operation(summary = "List rooms, newest first")
  PageResponse<RoomResponse> listRooms(
      @RequestParam(defaultValue = DEFAULT_LIMIT) @Min(1) @Max(Limits.PAGE_SIZE_MAX) int limit,
      @RequestParam(required = false) @Nullable String cursor) {
    return PageResponse.from(rooms.list(new PageQuery(limit, cursor)), RoomResponse::from);
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(summary = "Create a room")
  ResponseEntity<RoomResponse> createRoom(
      @Valid @RequestBody CreateRoomRequest request, Principal principal) {
    var room = rooms.create(CurrentUser.id(principal), new CreateRoom(request.name()));
    return ResponseEntity.created(URI.create("/api/v1/rooms/" + room.id()))
        .body(RoomResponse.from(room));
  }

  @GetMapping("/{roomId}")
  @Operation(summary = "Get a room")
  RoomResponse getRoom(@PathVariable UUID roomId) {
    return RoomResponse.from(rooms.get(roomId));
  }

  @GetMapping("/{roomId}/stats")
  @Operation(summary = "Get the statistics of a room")
  RoomStatsResponse getRoomStats(@PathVariable UUID roomId) {
    return RoomStatsResponse.from(stats.get(roomId));
  }
}

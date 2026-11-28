package io.github.g1thappens.chat.api.rpc;

import com.google.protobuf.Timestamp;
import io.github.g1thappens.chat.api.proto.v1.Message;
import io.github.g1thappens.chat.api.proto.v1.Room;
import io.github.g1thappens.chat.api.proto.v1.User;
import io.github.g1thappens.chat.service.model.FieldViolation;
import io.github.g1thappens.chat.service.model.InvalidInputException;
import io.github.g1thappens.chat.service.model.Limits;
import io.github.g1thappens.chat.service.model.MessageView;
import io.github.g1thappens.chat.service.model.PageQuery;
import io.github.g1thappens.chat.service.model.RoomView;
import io.github.g1thappens.chat.service.model.UserView;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * Maps between the messages of {@code chat.proto} and the service layer.
 *
 * <p>Protobuf has no {@code null}, an unset string is empty. So optional values of the service
 * layer travel as empty strings and come back as {@code null}.
 */
public final class ProtoMapper {

  private static final Pattern WORD_START = Pattern.compile("(?<=[a-z0-9])[A-Z]");

  private ProtoMapper() {}

  static User user(UserView user) {
    return User.newBuilder()
        .setId(user.id().toString())
        .setUsername(user.username())
        .setDisplayName(user.displayName())
        .setCreateTime(timestamp(user.createdAt()))
        .build();
  }

  static Room room(RoomView room) {
    return Room.newBuilder()
        .setId(room.id().toString())
        .setName(room.name())
        .setCreatedBy(room.createdBy().toString())
        .setCreateTime(timestamp(room.createdAt()))
        .build();
  }

  public static Message message(MessageView message) {
    return Message.newBuilder()
        .setId(message.id().toString())
        .setRoomId(message.roomId().toString())
        .setSeq(message.seq())
        .setAuthorId(message.authorId().toString())
        .setText(message.text())
        .setClientMessageId(emptyIfNull(message.clientMessageId()))
        .setCreateTime(timestamp(message.createdAt()))
        .build();
  }

  /**
   * The page a List request asks for, following AIP-158: no page size means the default, one above
   * the maximum means the maximum (other protocols reject it).
   *
   * @throws InvalidInputException if the page size is negative
   */
  static PageQuery page(int pageSize, String pageToken) {
    if (pageSize < 0) {
      throw new InvalidInputException("pageSize", "must not be negative");
    }
    var limit = pageSize == 0 ? Limits.PAGE_SIZE_DEFAULT : Math.min(pageSize, Limits.PAGE_SIZE_MAX);
    return new PageQuery(limit, nullIfEmpty(pageToken));
  }

  public static String emptyIfNull(@Nullable String value) {
    return value == null ? "" : value;
  }

  public static @Nullable String nullIfEmpty(String value) {
    return value.isEmpty() ? null : value;
  }

  /**
   * Invalid input named as in the contract: the service layer says {@code roomId must be a UUID}, a
   * client of {@code chat.proto} reads {@code room_id must be a UUID}.
   */
  public static String describe(List<FieldViolation> violations) {
    return violations.stream()
        .map(violation -> fieldPath(violation.field()) + " " + violation.detail())
        .collect(Collectors.joining("; "));
  }

  /**
   * The request field behind a field of the service layer, in snake_case and as the path from the
   * request message that AIP-193 asks for.
   */
  static String fieldPath(String field) {
    return switch (field) {
      case "cursor" -> "page_token";
      case "name" -> "room.name"; // the only name in the contract is that of a room to create
      default -> WORD_START.matcher(field).replaceAll("_$0").toLowerCase(Locale.ROOT);
    };
  }

  private static Timestamp timestamp(Instant instant) {
    return Timestamp.newBuilder()
        .setSeconds(instant.getEpochSecond())
        .setNanos(instant.getNano())
        .build();
  }
}

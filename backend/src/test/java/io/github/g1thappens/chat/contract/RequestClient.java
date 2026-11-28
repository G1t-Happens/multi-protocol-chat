package io.github.g1thappens.chat.contract;

import io.github.g1thappens.chat.service.model.MessageView;
import io.github.g1thappens.chat.service.model.RoomView;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A request/response protocol, driven through its real transport like an external client would.
 * Every error response becomes a {@link ProtocolError}, so the contracts can compare protocols
 * directly.
 */
interface RequestClient {

  String name();

  /** The same protocol, authenticated with another access token or with none. */
  RequestClient withAccessToken(@Nullable String accessToken);

  RoomView createRoom(String name);

  /** Takes the ID as text, so the error contract can also send an invalid one. */
  RoomView getRoom(String roomId);

  MessageView postMessage(UUID roomId, String text, @Nullable String clientMessageId);

  Page<MessageView> listMessages(UUID roomId, int limit, @Nullable String cursor);
}

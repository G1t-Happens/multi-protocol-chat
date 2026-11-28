package io.github.g1thappens.chat.contract;

import io.github.g1thappens.chat.service.model.MessageView;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import reactor.core.publisher.Flux;

/**
 * A streaming protocol, driven through its real transport like an external client would. A rejected
 * handshake or an error event ends the stream with a {@link ProtocolError}.
 */
interface StreamClient {

  String name();

  /** Value of the {@code transport} tag under which {@code chat.streams.active} counts it. */
  String transport();

  /** The same protocol, authenticated with another access token or with none. */
  StreamClient withAccessToken(@Nullable String accessToken);

  /**
   * The messages of a room after {@code afterSeq}, or only new ones without it. Subscribing opens a
   * connection, cancelling closes it.
   */
  Flux<MessageView> subscribe(UUID roomId, @Nullable Long afterSeq);
}

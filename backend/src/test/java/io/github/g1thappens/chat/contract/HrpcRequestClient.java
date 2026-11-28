package io.github.g1thappens.chat.contract;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.protobuf.Message;
import com.google.protobuf.Parser;
import io.github.g1thappens.chat.api.proto.hrpc.HrpcProto;
import io.github.g1thappens.chat.api.proto.v1.CreateRoomRequest;
import io.github.g1thappens.chat.api.proto.v1.GetRoomRequest;
import io.github.g1thappens.chat.api.proto.v1.ListMessagesRequest;
import io.github.g1thappens.chat.api.proto.v1.ListMessagesResponse;
import io.github.g1thappens.chat.api.proto.v1.PostMessageRequest;
import io.github.g1thappens.chat.api.proto.v1.Room;
import io.github.g1thappens.chat.service.model.MessageView;
import io.github.g1thappens.chat.service.model.RoomView;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * hRPC request/response calls, written strictly after the specification with the JDK's HTTP client,
 * since there's no maintained hRPC client to test against. Besides its result, every call checks
 * what the specification requires of each response, successful or not.
 */
final class HrpcRequestClient implements RequestClient {

  private static final HttpClient HTTP =
      HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

  private final int port;
  private final @Nullable String accessToken;

  HrpcRequestClient(int port, @Nullable String accessToken) {
    this.port = port;
    this.accessToken = accessToken;
  }

  @Override
  public String name() {
    return "hRPC";
  }

  @Override
  public RequestClient withAccessToken(@Nullable String accessToken) {
    return new HrpcRequestClient(port, accessToken);
  }

  @Override
  public RoomView createRoom(String name) {
    var request = CreateRoomRequest.newBuilder().setRoom(Room.newBuilder().setName(name)).build();
    return ProtoViews.room(call("CreateRoom", request, Room.parser()));
  }

  @Override
  public RoomView getRoom(String roomId) {
    var request = GetRoomRequest.newBuilder().setRoomId(roomId).build();
    return ProtoViews.room(call("GetRoom", request, Room.parser()));
  }

  @Override
  public MessageView postMessage(UUID roomId, String text, @Nullable String clientMessageId) {
    var request = PostMessageRequest.newBuilder().setRoomId(roomId.toString()).setText(text);
    if (clientMessageId != null) {
      request.setClientMessageId(clientMessageId);
    }
    var parser = io.github.g1thappens.chat.api.proto.v1.Message.parser();
    return ProtoViews.message(call("PostMessage", request.build(), parser));
  }

  @Override
  public Page<MessageView> listMessages(UUID roomId, int limit, @Nullable String cursor) {
    var request = ListMessagesRequest.newBuilder().setRoomId(roomId.toString()).setPageSize(limit);
    if (cursor != null) {
      request.setPageToken(cursor);
    }
    var response = call("ListMessages", request.build(), ListMessagesResponse.parser());
    return new Page<>(
        response.getMessagesList().stream().map(ProtoViews::message).toList(),
        response.getNextPageToken().isEmpty() ? null : response.getNextPageToken());
  }

  /**
   * A unary request after the specification: a POST of the serialized message to the RPC's path.
   */
  private <T> T call(String rpc, Message request, Parser<T> responseParser) {
    var call =
        HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/chat.v1.ChatService/" + rpc))
            .header("Content-Type", "application/hrpc")
            .header("Hrpc-Version", "1")
            .POST(HttpRequest.BodyPublishers.ofByteArray(request.toByteArray()));
    if (accessToken != null) {
      call.header("Authorization", "Bearer " + accessToken);
    }
    try {
      var response = HTTP.send(call.build(), HttpResponse.BodyHandlers.ofByteArray());
      var headers = response.headers();
      assertThat(headers.firstValue("Content-Type"))
          .as("Content-Type")
          .hasValue("application/hrpc");
      assertThat(headers.firstValue("Hrpc-Version")).as("Hrpc-Version").hasValue("1");
      if (response.statusCode() != 200) {
        throw ProtocolError.fromHrpcError(HrpcProto.Error.parseFrom(response.body()));
      }
      return responseParser.parseFrom(response.body());
    } catch (IOException exception) {
      throw new UncheckedIOException(exception);
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(exception);
    }
  }
}

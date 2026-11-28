package io.github.g1thappens.chat.contract;

import io.github.g1thappens.chat.service.model.MessageView;
import io.github.g1thappens.chat.service.model.RoomView;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.graphql.client.GraphQlClient;
import org.springframework.graphql.client.HttpSyncGraphQlClient;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * GraphQL over HTTP. A failed field comes among the errors of a response with status 200; only a
 * request without a valid access token is refused with problem details before GraphQL sees it.
 */
final class GraphQlRequestClient implements RequestClient {

  private final int port;
  private final HttpSyncGraphQlClient graphQl;

  GraphQlRequestClient(int port, @Nullable String accessToken) {
    this.port = port;
    var http =
        RestClient.builder()
            .baseUrl("http://localhost:" + port + "/graphql")
            .defaultHeaders(headers -> {
              if (accessToken != null) {
                headers.setBearerAuth(accessToken);
              }
            })
            .build();
    this.graphQl = HttpSyncGraphQlClient.create(http);
  }

  @Override
  public String name() {
    return "GraphQL";
  }

  @Override
  public RequestClient withAccessToken(@Nullable String accessToken) {
    return new GraphQlRequestClient(port, accessToken);
  }

  @Override
  public RoomView createRoom(String name) {
    var document =
        "mutation($input: CreateRoomInput!) { createRoom(input: $input) { %s } }"
            .formatted(GraphQlViews.ROOM_FIELDS);
    var request = graphQl.document(document).variable("input", Map.of("name", name));
    return entity(request, "createRoom", GraphQlViews.Room.class).view();
  }

  @Override
  public RoomView getRoom(String roomId) {
    var document = "query($id: ID!) { room(id: $id) { %s } }".formatted(GraphQlViews.ROOM_FIELDS);
    var request = graphQl.document(document).variable("id", roomId);
    return entity(request, "room", GraphQlViews.Room.class).view();
  }

  @Override
  public MessageView postMessage(UUID roomId, String text, @Nullable String clientMessageId) {
    var document =
        "mutation($input: PostMessageInput!) { postMessage(input: $input) { %s } }"
            .formatted(GraphQlViews.MESSAGE_FIELDS);
    var input = new HashMap<String, @Nullable Object>(); // unlike Map.of, it accepts a null value
    input.put("roomId", roomId);
    input.put("text", text);
    input.put("clientMessageId", clientMessageId);
    var request = graphQl.document(document).variable("input", input);
    return entity(request, "postMessage", GraphQlViews.Message.class).view();
  }

  @Override
  public Page<MessageView> listMessages(UUID roomId, int limit, @Nullable String cursor) {
    var document =
        """
        query($id: ID!, $first: Int!, $after: String) {
          room(id: $id) {
            messages(first: $first, after: $after) {
              edges { node { %s } }
              pageInfo { hasNextPage endCursor }
            }
          }
        }
        """
            .formatted(GraphQlViews.MESSAGE_FIELDS);
    var request =
        graphQl
            .document(document)
            .variable("id", roomId)
            .variable("first", limit)
            .variable("after", cursor);
    return entity(request, "room.messages", GraphQlViews.MessageConnection.class).page();
  }

  /** Runs a request and reads the field at the path, unless the response carries errors. */
  private static <T> T entity(GraphQlClient.RequestSpec request, String path, Class<T> type) {
    try {
      var response = request.executeSync();
      if (!response.getErrors().isEmpty()) {
        throw ProtocolError.fromGraphQlErrors(response.getErrors());
      }
      return Objects.requireNonNull(response.field(path).toEntity(type), () -> "no " + path);
    } catch (RestClientResponseException refused) {
      throw ProtocolError.fromProblemDetails(refused.getResponseBodyAsString());
    }
  }
}

package io.github.g1thappens.chat;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManagerFactory;
import java.util.Map;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistry;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.graphql.ResponseError;
import org.springframework.graphql.client.GraphQlClient;
import org.springframework.graphql.client.HttpSyncGraphQlClient;
import org.springframework.web.client.RestClient;

/**
 * The cost of a GraphQL request is bounded: references are loaded in batches, so the number of SQL
 * statements doesn't grow with the page size, and a request that nests too deep or asks for too
 * many objects is refused before it runs. Introspection is off outside the dev profile.
 */
@IntegrationTest
class GraphQlQueryCostIT {

  private static final String ROOMS =
      """
      query($first: Int!) {
        rooms(first: $first) {
          edges { node { name createdBy { username } stats { messageCount } } }
        }
      }
      """;
  private static final String MESSAGES =
      """
      query($id: ID!, $first: Int!) {
        room(id: $id) {
          messages(first: $first) { edges { node { text author { username } room { name } } } }
        }
      }
      """;

  private final HttpSyncGraphQlClient graphQl;
  private final Statistics statistics;
  private final RabbitListenerEndpointRegistry eventListeners;

  GraphQlQueryCostIT(
      @LocalServerPort int port,
      EntityManagerFactory entityManagerFactory,
      RabbitListenerEndpointRegistry eventListeners) {
    this.eventListeners = eventListeners;
    this.graphQl =
        HttpSyncGraphQlClient.builder(RestClient.create())
            .url("http://localhost:" + port + "/graphql")
            .header("Authorization", "Bearer " + TestUser.register(port).accessToken())
            .build();
    this.statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
  }

  @Test
  void statements_do_not_grow_with_a_page_of_rooms_and_their_creators_and_statistics() {
    for (var i = 0; i < 6; i++) {
      createRoom();
    }

    assertThat(statementsOf(graphQl.document(ROOMS).variable("first", 6)))
        .isEqualTo(statementsOf(graphQl.document(ROOMS).variable("first", 2)));
  }

  @Test
  void statements_do_not_grow_with_a_page_of_messages_and_their_authors_and_rooms() {
    var roomId = createRoom();
    for (var i = 1; i <= 6; i++) {
      graphQl
          .document("mutation($input: PostMessageInput!) { postMessage(input: $input) { id } }")
          .variable("input", Map.of("roomId", roomId, "text", "Message " + i))
          .executeSync();
    }

    var messages = graphQl.document(MESSAGES).variable("id", roomId);

    assertThat(statementsOf(messages.variable("first", 6)))
        .isEqualTo(statementsOf(messages.variable("first", 2)));
  }

  @Test
  void request_nested_deeper_than_eight_fields_is_refused() {
    var tenDeep =
        """
        { rooms(first: 1) { edges { node { messages(first: 1) { edges { node {
          room { createdBy { id } }
        } } } } } } }
        """;

    assertThat(errorOf(tenDeep).getMessage()).contains("maximum query depth exceeded");
  }

  @Test
  void request_for_a_page_of_messages_in_every_room_of_a_page_is_refused() {
    var messagesOfTwentyRooms =
        """
        { rooms(first: 20) { edges { node {
          messages(first: 20) { edges { node { text } } }
        } } } }
        """;

    assertThat(errorOf(messagesOfTwentyRooms).getMessage())
        .contains("maximum query complexity exceeded");
  }

  @Test
  void introspection_is_refused() {
    assertThat(errorOf("{ __schema { queryType { name } } }").getMessage())
        .containsIgnoringCase("introspection");
  }

  private String createRoom() {
    var roomId =
        graphQl
            .document("mutation($input: CreateRoomInput!) { createRoom(input: $input) { id } }")
            .variable("input", Map.of("name", TestData.roomName()))
            .retrieveSync("createRoom.id")
            .toEntity(String.class);
    assertThat(roomId).isNotNull();
    return roomId;
  }

  /**
   * The number of SQL statements a request runs. Tests run one after another and the event
   * consumers pause meanwhile, since they run statements of their own, e.g. for messages that a
   * test just posted.
   */
  private long statementsOf(GraphQlClient.RequestSpec request) {
    eventListeners.stop(); // waits for events in progress, the others wait in their queues
    statistics.setStatisticsEnabled(true);
    try {
      statistics.clear();
      var response = request.executeSync();
      assertThat(response.getErrors()).isEmpty();
      return statistics.getPrepareStatementCount();
    } finally {
      statistics.setStatisticsEnabled(false);
      eventListeners.start();
    }
  }

  private ResponseError errorOf(String document) {
    var response = graphQl.document(document).executeSync();
    assertThat(response.getErrors()).hasSize(1);
    assertThat(response.<Object>getData()).as("nothing ran").isNull();
    return response.getErrors().getFirst();
  }
}

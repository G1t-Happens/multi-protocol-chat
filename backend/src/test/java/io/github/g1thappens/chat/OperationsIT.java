package io.github.g1thappens.chat;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.grpc.Channel;
import io.grpc.health.v1.HealthCheckRequest;
import io.grpc.health.v1.HealthCheckResponse.ServingStatus;
import io.grpc.health.v1.HealthGrpc;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.grpc.client.GrpcChannelFactory;
import org.springframework.web.client.RestClient;

/**
 * The operational contract: probes, exposed endpoints and metrics on the management port, and the
 * health service of the gRPC server.
 */
@IntegrationTest
class OperationsIT {

  private final RestClient management;
  private final Channel grpc;

  OperationsIT(@LocalManagementPort int managementPort, GrpcChannelFactory grpcChannels) {
    this.management = RestClient.create("http://localhost:" + managementPort);
    this.grpc = grpcChannels.createChannel("chat");
  }

  @ParameterizedTest
  @ValueSource(strings = {"/actuator/health/liveness", "/actuator/health/readiness"})
  void probe_reports_up(String path) {
    var health = management.get().uri(path).retrieve().body(Health.class);

    assertThat(health).isEqualTo(new Health("UP"));
  }

  @Test
  void grpc_health_service_reports_serving_without_an_access_token() {
    var health = HealthGrpc.newBlockingStub(grpc).check(HealthCheckRequest.getDefaultInstance());

    assertThat(health.getStatus()).isEqualTo(ServingStatus.SERVING);
  }

  @Test
  void only_health_info_and_prometheus_are_exposed() {
    var discovery = management.get().uri("/actuator").retrieve().body(Discovery.class);

    assertThat(discovery).isNotNull();
    assertThat(discovery.links())
        .containsOnlyKeys("self", "health", "health-path", "info", "prometheus");
  }

  @Test
  void prometheus_endpoint_serves_jvm_and_chat_metrics() {
    var scrape = management.get().uri("/actuator/prometheus").retrieve().body(String.class);

    assertThat(scrape)
        .contains(
            "jvm_memory_used_bytes",
            "chat_messages_posted_total",
            "chat_streams_active{transport=\"sse\"}",
            "chat_streams_active{transport=\"websocket\"}",
            "chat_streams_active{transport=\"grpc\"}",
            "chat_streams_active{transport=\"hrpc\"}",
            "chat_streams_active{transport=\"graphql\"}",
            "chat_events_published_total",
            "chat_events_consumed_total",
            "chat_webhooks_deliveries_total");
  }

  private record Health(String status) {}

  private record Discovery(@JsonProperty("_links") Map<String, Object> links) {}
}

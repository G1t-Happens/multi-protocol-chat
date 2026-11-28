package io.github.g1thappens.chat;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.grpc.test.autoconfigure.AutoConfigureTestGrpcTransport;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.TestConstructor.AutowireMode;

/**
 * Marks a full-stack integration test against real infrastructure.
 *
 * <p>All integration tests share exactly this configuration and so one cached Spring context, which
 * means the containers start only once per run. Don't add {@code @MockitoBean} or
 * {@code @DirtiesContext} here, both force another context.
 *
 * <p>Metrics exporters are on like in production ({@link AutoConfigureMetrics}); otherwise Boot
 * would replace them with an in-memory registry and hide the Prometheus endpoint.
 *
 * <p>gRPC uses the in-process transport ({@link AutoConfigureTestGrpcTransport}): the whole server
 * stack with its interceptors, just without a network port. Tests get their channels from the
 * {@code GrpcChannelFactory} bean.
 *
 * <p>Test classes get their beans through the constructor, like production code, without
 * {@code @Autowired}.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureMetrics
@AutoConfigureTestGrpcTransport
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestConstructor(autowireMode = AutowireMode.ALL)
public @interface IntegrationTest {}

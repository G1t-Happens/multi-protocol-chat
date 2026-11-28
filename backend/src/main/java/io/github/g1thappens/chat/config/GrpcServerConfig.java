package io.github.g1thappens.chat.config;

import org.springframework.boot.grpc.server.autoconfigure.GrpcServerExecutorProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.VirtualThreadTaskExecutor;

/** Runs gRPC calls on virtual threads, like every other request. */
@Configuration(proxyBeanMethods = false)
class GrpcServerConfig {

  /**
   * Boot doesn't apply {@code spring.threads.virtual.enabled} to the gRPC server, which uses a pool
   * of platform threads by default. The executor isn't a bean: as the application's {@code
   * Executor} it would replace Boot's task executor, which Spring MVC needs to write server-sent
   * events.
   */
  @Bean
  GrpcServerExecutorProvider grpcServerExecutorProvider() {
    var executor = new VirtualThreadTaskExecutor("grpc-");
    return () -> executor;
  }
}

package io.github.g1thappens.chat.config;

import java.time.Clock;
import java.time.ZoneOffset;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The one clock of the application. */
@Configuration(proxyBeanMethods = false)
class ClockConfig {

  /**
   * UTC clock that ticks in whole milliseconds. Milliseconds survive every format unchanged
   * (PostgreSQL {@code timestamptz}, JSON, Protobuf and the GraphQL {@code DateTime} scalar with
   * its three fraction digits); with a finer clock the same message could differ between protocols.
   */
  @Bean
  Clock clock() {
    return Clock.tickMillis(ZoneOffset.UTC);
  }
}

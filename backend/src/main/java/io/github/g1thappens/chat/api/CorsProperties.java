package io.github.g1thappens.chat.api;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Cross-origin access for browsers.
 *
 * @param allowedOrigins origins that may call the API; empty by default, so browsers on other
 *     origins are refused
 */
@ConfigurationProperties("chat.security.cors")
public record CorsProperties(@DefaultValue List<String> allowedOrigins) {

  public CorsProperties {
    allowedOrigins = List.copyOf(allowedOrigins);
  }
}

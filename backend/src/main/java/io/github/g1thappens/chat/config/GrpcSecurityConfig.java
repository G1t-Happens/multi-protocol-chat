package io.github.g1thappens.chat.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.server.GlobalServerInterceptor;
import org.springframework.grpc.server.security.AuthenticationProcessInterceptor;
import org.springframework.grpc.server.security.BearerTokenAuthenticationExtractor;
import org.springframework.grpc.server.security.GrpcSecurity;
import org.springframework.security.authentication.AuthenticationManager;

/** Bearer token security for all gRPC calls, with the same token validation as HTTP. */
@Configuration(proxyBeanMethods = false)
class GrpcSecurityConfig {

  /**
   * Checks {@code authorization: Bearer <token>} with the shared authentication manager. gRPC's own
   * services, health and reflection, are public like their HTTP counterparts; everything else needs
   * a valid access token.
   */
  @Bean
  @GlobalServerInterceptor
  AuthenticationProcessInterceptor grpcAuthentication(
      GrpcSecurity grpc, AuthenticationManager authenticationManager) throws Exception {
    return grpc.authenticationManager(authenticationManager)
        .authenticationExtractor(new BearerTokenAuthenticationExtractor())
        .authorizeRequests(
            requests -> requests.methods("grpc.*/*").permitAll().allRequests().authenticated())
        .build();
  }
}

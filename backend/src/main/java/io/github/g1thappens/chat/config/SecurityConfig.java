package io.github.g1thappens.chat.config;

import io.github.g1thappens.chat.api.CorsProperties;
import io.github.g1thappens.chat.api.rpc.HrpcMessageConverter;
import io.github.g1thappens.chat.service.StreamTickets;
import io.github.g1thappens.chat.service.UserAccounts;
import jakarta.servlet.DispatcherType;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationProvider;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/** Stateless bearer token security for all HTTP endpoints. */
@Configuration(proxyBeanMethods = false)
class SecurityConfig {

  @Bean
  SecurityFilterChain securityFilterChain(
      HttpSecurity http,
      AuthenticationManager authenticationManager,
      StreamTickets streamTickets,
      ErrorResponses errorResponses)
      throws Exception {
    var authErrors = new AuthErrorHandlers(errorResponses);
    return http.authorizeHttpRequests(requests ->
            requests
                // errors rendered by the servlet container keep their status instead of 401
                .dispatcherTypeMatchers(DispatcherType.ERROR)
                .permitAll()
                .requestMatchers(EndpointRequest.toAnyEndpoint())
                .permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login")
                .permitAll()
                // signed with the hook's secret instead of an access token
                .requestMatchers(HttpMethod.POST, "/api/v1/incoming-hooks/*")
                .permitAll()
                // browsers can't set headers on this handshake, so the token comes with the first
                // message of the connection, which fails without a valid one
                .requestMatchers(HttpMethod.GET, "/graphql-ws")
                .permitAll()
                // only enabled in the dev profile
                .requestMatchers(
                    "/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**", "/graphiql")
                .permitAll()
                .anyRequest()
                .authenticated())
        .oauth2ResourceServer(resourceServer ->
            resourceServer
                .jwt(jwt -> jwt.authenticationManager(authenticationManager))
                // browsers can't set headers for EventSource and WebSocket, hence one-time tickets
                .bearerTokenResolver(new StreamTicketBearerTokenResolver(streamTickets))
                // RFC 9728 metadata is on by default, tokens aren't bound to certificates
                .protectedResourceMetadata(metadata ->
                    metadata.protectedResourceMetadataCustomizer(
                        builder -> builder.tlsClientCertificateBoundAccessTokens(false)))
                .authenticationEntryPoint(authErrors)
                .accessDeniedHandler(authErrors))
        .exceptionHandling(exceptions ->
            exceptions.authenticationEntryPoint(authErrors).accessDeniedHandler(authErrors))
        .sessionManagement(
            sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .csrf(AbstractHttpConfigurer::disable) // no cookies, tokens only travel in headers
        .cors(Customizer.withDefaults())
        .headers(headers ->
            headers.contentSecurityPolicy(csp -> csp.policyDirectives("frame-ancestors 'none'")))
        .build();
  }

  /** One manager for all protocols: passwords for the login, access tokens for the rest. */
  @Bean
  AuthenticationManager authenticationManager(
      UserAccounts userAccounts, PasswordEncoder passwordEncoder, JwtDecoder jwtDecoder) {
    var passwords = new DaoAuthenticationProvider(userAccounts);
    passwords.setPasswordEncoder(passwordEncoder);
    return new ProviderManager(passwords, new JwtAuthenticationProvider(jwtDecoder));
  }

  /** bcrypt, with the algorithm as prefix of the hash, so it can be changed later. */
  @Bean
  PasswordEncoder passwordEncoder() {
    return PasswordEncoderFactories.createDelegatingPasswordEncoder();
  }

  /**
   * Browsers on the origins in {@code chat.security.cors.allowed-origins} may call every endpoint.
   * The WebSocket handshakes check the same list: the chat and hRPC set it themselves, Boot's
   * GraphQL endpoint reads it as {@code spring.graphql.cors.allowed-origins} (application.yaml).
   */
  @Bean
  CorsConfigurationSource corsConfigurationSource(CorsProperties properties) {
    var configuration = new CorsConfiguration();
    configuration.setAllowedOrigins(properties.allowedOrigins());
    configuration.setAllowedMethods(List.of("GET", "POST", "DELETE"));
    configuration.setAllowedHeaders(
        List.of(
            HttpHeaders.AUTHORIZATION,
            HttpHeaders.CONTENT_TYPE,
            HrpcMessageConverter.VERSION_HEADER,
            "traceparent")); // W3C Trace Context, a browser may start the trace of its request
    configuration.setExposedHeaders(
        List.of(
            HttpHeaders.LOCATION,
            HttpHeaders.WWW_AUTHENTICATE,
            HrpcMessageConverter.VERSION_HEADER));
    configuration.setMaxAge(Duration.ofHours(1));
    var source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/**", configuration);
    return source;
  }
}

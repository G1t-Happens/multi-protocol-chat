package io.github.g1thappens.chat.config;

import io.github.g1thappens.chat.service.JwtProperties;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtAudienceValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/** Issues and verifies the access tokens with a shared HS256 key. */
@Configuration(proxyBeanMethods = false)
class JwtConfig {

  @Bean
  JwtEncoder jwtEncoder(JwtProperties properties) {
    return NimbusJwtEncoder.withSecretKey(properties.secretKey())
        .algorithm(MacAlgorithm.HS256)
        .build();
  }

  /** The one decoder for all protocols: signature, expiry, issuer and audience must match. */
  @Bean
  JwtDecoder jwtDecoder(JwtProperties properties) {
    var decoder =
        NimbusJwtDecoder.withSecretKey(properties.secretKey())
            .macAlgorithm(MacAlgorithm.HS256)
            .build();
    decoder.setJwtValidator(
        JwtValidators.createDefaultWithValidators(
            List.of(
                new JwtIssuerValidator(properties.issuer()),
                new JwtAudienceValidator(properties.audience()))));
    return decoder;
  }
}

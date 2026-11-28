package io.github.g1thappens.chat.service;

import io.github.g1thappens.chat.service.model.AccessToken;
import io.github.g1thappens.chat.service.model.Credentials;
import io.github.g1thappens.chat.service.model.Limits;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

/** Logs users in: checks their credentials and issues a self-signed access token. */
@Service
public class AuthService {

  private static final Pattern USERNAME = Pattern.compile(Limits.USERNAME_PATTERN);

  private final AuthenticationManager authenticationManager;
  private final JwtEncoder jwtEncoder;
  private final JwtProperties properties;
  private final Clock clock;

  public AuthService(
      AuthenticationManager authenticationManager,
      JwtEncoder jwtEncoder,
      JwtProperties properties,
      Clock clock) {
    this.authenticationManager = authenticationManager;
    this.jwtEncoder = jwtEncoder;
    this.properties = properties;
    this.clock = clock;
  }

  /**
   * Checks the credentials and issues an access token with the user ID as subject.
   *
   * <p>An unknown username and a wrong password fail the same way, also in their timing, which
   * {@code DaoAuthenticationProvider} takes care of. Credentials that no account can have fail
   * right away: a username outside {@link Limits#USERNAME_PATTERN}, so the database never sees it,
   * and a password over 72 bytes, of which bcrypt would only compare the first 72. That reveals
   * nothing beyond these public rules.
   *
   * @throws AuthenticationException if the credentials are wrong, or an {@code
   *     AuthenticationServiceException} if they couldn't be checked, e.g. without a database
   */
  public AccessToken login(Credentials credentials) {
    if (!USERNAME.matcher(credentials.username()).matches()
        || credentials.password().getBytes(StandardCharsets.UTF_8).length
            > Limits.PASSWORD_MAX_BYTES) {
      throw new BadCredentialsException("Bad credentials");
    }
    var authentication =
        authenticationManager.authenticate(
            UsernamePasswordAuthenticationToken.unauthenticated(
                credentials.username(), credentials.password()));
    if (!(authentication.getPrincipal() instanceof UserAccounts.Account account)) {
      throw new IllegalStateException("Unexpected principal of a password login");
    }
    var issuedAt = clock.instant();
    var claims =
        JwtClaimsSet.builder()
            .issuer(properties.issuer())
            .audience(List.of(properties.audience()))
            .subject(account.id().toString())
            .claim("username", account.username())
            .issuedAt(issuedAt)
            .expiresAt(issuedAt.plus(properties.ttl()))
            .build();
    var token = jwtEncoder.encode(JwtEncoderParameters.from(claims));
    return new AccessToken(token.getTokenValue(), properties.ttl());
  }
}

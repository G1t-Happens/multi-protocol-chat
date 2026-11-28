package io.github.g1thappens.chat.api.request.rest;

import io.github.g1thappens.chat.service.AuthService;
import io.github.g1thappens.chat.service.StreamTickets;
import io.github.g1thappens.chat.service.UserService;
import io.github.g1thappens.chat.service.model.Credentials;
import io.github.g1thappens.chat.service.model.RegisterUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Auth")
class AuthController {

  private final UserService users;
  private final AuthService auth;
  private final StreamTickets streamTickets;

  AuthController(UserService users, AuthService auth, StreamTickets streamTickets) {
    this.users = users;
    this.auth = auth;
    this.streamTickets = streamTickets;
  }

  @PostMapping("/register")
  @ResponseStatus(HttpStatus.CREATED)
  @SecurityRequirements
  @Operation(summary = "Register a new user")
  ResponseEntity<UserResponse> register(@Valid @RequestBody RegisterRequest request) {
    var user =
        users.register(
            new RegisterUser(request.username(), request.displayName(), request.password()));
    return ResponseEntity.created(URI.create("/api/v1/users/" + user.id()))
        .body(UserResponse.from(user));
  }

  @PostMapping("/login")
  @SecurityRequirements
  @Operation(summary = "Exchange username and password for an access token")
  @ApiResponse(responseCode = "200", description = "OK")
  @ApiResponse(responseCode = "401", description = "Invalid username or password")
  TokenResponse login(@Valid @RequestBody LoginRequest request) {
    return TokenResponse.from(auth.login(new Credentials(request.username(), request.password())));
  }

  @PostMapping("/stream-tickets")
  @Operation(
      summary = "Exchange the access token for a one-time stream ticket",
      description =
          "For browsers, which cannot send headers with EventSource and WebSocket. The ticket"
              + " authenticates a single stream as ?ticket= and refers to this access token.")
  StreamTicketResponse issueStreamTicket(@AuthenticationPrincipal Jwt accessToken) {
    return StreamTicketResponse.from(streamTickets.issue(accessToken.getTokenValue()));
  }
}

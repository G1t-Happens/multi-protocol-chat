package io.github.g1thappens.chat.api.request.rest;

import io.github.g1thappens.chat.api.CurrentUser;
import io.github.g1thappens.chat.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.security.Principal;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users")
@Tag(name = "Users")
class UserController {

  private final UserService users;

  UserController(UserService users) {
    this.users = users;
  }

  @GetMapping("/me")
  @Operation(summary = "Get the current user")
  UserResponse getMe(Principal principal) {
    return UserResponse.from(users.get(CurrentUser.id(principal)));
  }

  @GetMapping("/{userId}")
  @Operation(summary = "Get a user")
  UserResponse getUser(@PathVariable UUID userId) {
    return UserResponse.from(users.get(userId));
  }
}

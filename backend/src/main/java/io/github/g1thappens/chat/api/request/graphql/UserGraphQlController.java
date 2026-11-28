package io.github.g1thappens.chat.api.request.graphql;

import io.github.g1thappens.chat.api.CurrentUser;
import io.github.g1thappens.chat.service.UserService;
import io.github.g1thappens.chat.service.model.UserView;
import java.security.Principal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.stereotype.Controller;

/** Schema fields that lead to users. */
@Controller
class UserGraphQlController {

  private final UserService users;

  UserGraphQlController(UserService users) {
    this.users = users;
  }

  @QueryMapping
  UserView me(Principal principal) {
    return users.get(CurrentUser.id(principal));
  }

  @SchemaMapping(typeName = "User")
  OffsetDateTime createdAt(UserView user) {
    return user.createdAt().atOffset(ZoneOffset.UTC);
  }
}

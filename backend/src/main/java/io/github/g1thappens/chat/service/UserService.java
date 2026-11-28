package io.github.g1thappens.chat.service;

import io.github.g1thappens.chat.domain.User;
import io.github.g1thappens.chat.persistence.UserRepository;
import io.github.g1thappens.chat.service.model.ConflictException;
import io.github.g1thappens.chat.service.model.NotFoundException;
import io.github.g1thappens.chat.service.model.RegisterUser;
import io.github.g1thappens.chat.service.model.UserView;
import java.time.Clock;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Registers users and looks them up. */
@Service
public class UserService {

  private final UserRepository users;
  private final PasswordEncoder passwordEncoder;
  private final Clock clock;

  public UserService(UserRepository users, PasswordEncoder passwordEncoder, Clock clock) {
    this.users = users;
    this.passwordEncoder = passwordEncoder;
    this.clock = clock;
  }

  /**
   * Registers a new user.
   *
   * <p>Not transactional on purpose: hashing the password is slow by design and shouldn't hold a
   * database connection. The insert runs in the repository's own transaction.
   *
   * @throws ConflictException if the username is already taken
   */
  public UserView register(RegisterUser command) {
    // encode only returns null for a null password, which RegisterUser rules out
    var passwordHash = Objects.requireNonNull(passwordEncoder.encode(command.password()));
    var user = new User(command.username(), command.displayName(), passwordHash, clock.instant());
    try {
      return UserView.from(users.saveAndFlush(user));
    } catch (DataIntegrityViolationException exception) {
      if (DatabaseConstraints.violates(exception, "users_username_key")) {
        throw new ConflictException("Username %s is already taken".formatted(command.username()));
      }
      throw exception;
    }
  }

  /**
   * Returns the user with the given ID.
   *
   * @throws NotFoundException if the user does not exist
   */
  @Transactional(readOnly = true)
  public UserView get(UUID userId) {
    return users
        .findById(userId)
        .map(UserView::from)
        .orElseThrow(() -> new NotFoundException("User", userId));
  }

  /**
   * The users with the given IDs by their ID, in one query, for callers that resolve many
   * references at once. Unknown IDs are just missing.
   */
  @Transactional(readOnly = true)
  public Map<UUID, UserView> findAll(Set<UUID> userIds) {
    return users.findAllById(userIds).stream()
        .collect(Collectors.toUnmodifiableMap(User::getId, UserView::from));
  }
}

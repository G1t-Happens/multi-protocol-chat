package io.github.g1thappens.chat.service;

import io.github.g1thappens.chat.persistence.UserRepository;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Loads the stored password hash for Spring Security's login. */
@Service
public class UserAccounts implements UserDetailsService {

  private final UserRepository users;

  public UserAccounts(UserRepository users) {
    this.users = users;
  }

  @Override
  @Transactional(readOnly = true)
  public UserDetails loadUserByUsername(String username) {
    return users
        .findByUsername(username)
        .map(user -> new Account(user.getId(), user.getUsername(), user.getPasswordHash()))
        .orElseThrow(() -> new UsernameNotFoundException("Unknown username"));
  }

  /** The authenticated principal of a login; its ID becomes the token's subject. */
  record Account(UUID id, String username, String passwordHash) implements UserDetails {

    @Override
    public String getUsername() {
      return username;
    }

    @Override
    public String getPassword() {
      return passwordHash;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
      return List.of();
    }

    @Override
    public String toString() {
      return "Account[id=%s, username=%s, passwordHash=***]".formatted(id, username);
    }
  }
}

package io.github.g1thappens.chat.service.model;

import java.net.URI;
import java.net.URISyntaxException;

/**
 * Registers an outgoing webhook. Only valid instances can be created: the URL is absolute, uses
 * {@code http} or {@code https}, has a host, no user info and at most 2048 characters. Whether
 * plain {@code http} is allowed depends on the configuration, so the service decides that.
 */
public record CreateWebhook(String url) {

  public CreateWebhook {
    Require.present("url", url);
    if (url.length() > Limits.WEBHOOK_URL_MAX || !isWebUrl(url)) {
      throw new InvalidInputException(
          "url",
          "must be an absolute http or https URL with a host, without user info and at most "
              + Limits.WEBHOOK_URL_MAX
              + " characters");
    }
  }

  /** Whether the URL uses {@code https}. */
  public boolean secure() {
    return "https".equalsIgnoreCase(URI.create(url).getScheme());
  }

  private static boolean isWebUrl(String url) {
    try {
      var uri = new URI(url);
      var scheme = uri.getScheme();
      return ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
          && uri.getHost() != null
          && uri.getRawUserInfo() == null;
    } catch (URISyntaxException invalid) {
      return false;
    }
  }
}

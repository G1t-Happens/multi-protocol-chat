package io.github.g1thappens.chat.service;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.g1thappens.chat.service.model.WebhookHeaders;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * Standard Webhooks signatures, checked against the test vector of the reference implementations
 * (standard-webhooks/standard-webhooks, {@code TestScenario.validSigned()}).
 */
class WebhookSignerTest {

  private static final String SECRET = "whsec_MfKQ9r8GKYqrTwjUPD8ILPZIo2LaLaSw";
  private static final String WEBHOOK_ID = "msg_p5jXN8AQM9LWM0D4loKWxJek";
  private static final long TIMESTAMP = 1614265330;
  private static final String PAYLOAD = "{\"test\": 2432232314}";
  private static final String SIGNATURE = "v1,g0hM9SsE+OTPJTGt/tmIKtSyZlE3uFJELVlNIOLJ1OE=";

  private static final Duration TOLERANCE = Duration.ofMinutes(5);
  private static final Instant SENT = Instant.ofEpochSecond(TIMESTAMP);

  @Test
  void signs_the_official_test_vector() {
    var signature = WebhookSigner.sign(SECRET, WEBHOOK_ID, TIMESTAMP, bytes(PAYLOAD));

    assertThat(signature).isEqualTo(SIGNATURE);
  }

  @Test
  void verifies_the_official_test_vector_and_nothing_else() {
    assertThat(verify(SIGNATURE, PAYLOAD, SENT)).isTrue();
    assertThat(verify(SIGNATURE, "{\"test\": 2432232315}", SENT)).isFalse();
    assertThat(verify("v2" + SIGNATURE.substring(2), PAYLOAD, SENT)).as("other version").isFalse();
  }

  @Test
  void accepts_several_signatures_of_which_one_matches() {
    var other = "v1,Ceo5qEr07ixe2NLpvHk3FH9bwy/WavXrAFQ/9tdO6mc=";

    assertThat(verify(other + " " + SIGNATURE, PAYLOAD, SENT)).isTrue();
    assertThat(verify(other + " " + other, PAYLOAD, SENT)).isFalse();
  }

  @Test
  void accepts_a_timestamp_up_to_five_minutes_off() {
    assertThat(verify(SIGNATURE, PAYLOAD, SENT.plus(TOLERANCE))).isTrue();
    assertThat(verify(SIGNATURE, PAYLOAD, SENT.minus(TOLERANCE))).isTrue();
    assertThat(verify(SIGNATURE, PAYLOAD, SENT.plus(TOLERANCE).plusSeconds(1))).isFalse();
    assertThat(verify(SIGNATURE, PAYLOAD, SENT.minus(TOLERANCE).minusSeconds(1))).isFalse();
  }

  private static boolean verify(String signatures, String payload, Instant now) {
    var headers = new WebhookHeaders(WEBHOOK_ID, Long.toString(TIMESTAMP), signatures);
    return WebhookSigner.verify(SECRET, headers, bytes(payload), now, TOLERANCE);
  }

  private static byte[] bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }
}

package io.github.g1thappens.chat.api.rpc;

import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.Message;
import com.google.protobuf.Parser;
import java.io.IOException;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpOutputMessage;
import org.springframework.http.MediaType;
import org.springframework.http.converter.AbstractHttpMessageConverter;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.stereotype.Component;

/**
 * Reads and writes Protobuf messages as {@code application/hrpc}, the form of every hRPC request
 * and response over HTTP: the body is the serialized message and nothing else.
 *
 * <p>Everything it writes carries {@code Hrpc-Version}. Responses and errors both go through this
 * converter, so no answer of the hRPC API lacks the header.
 */
@Component
public final class HrpcMessageConverter extends AbstractHttpMessageConverter<Message> {

  public static final MediaType MEDIA_TYPE = new MediaType("application", "hrpc");
  public static final String VERSION_HEADER = "Hrpc-Version";

  /** Version of the hRPC specification that this API implements. */
  public static final String VERSION = "1";

  /** Largest accepted request message, the same limit as in all other protocols. */
  private static final int MAX_REQUEST_BYTES = 64 * 1024;

  /** Generated messages only offer their parser through static methods, looked up once per type. */
  private static final ClassValue<Parser<? extends Message>> PARSERS =
      new ClassValue<>() {
        @Override
        protected Parser<? extends Message> computeValue(Class<?> type) {
          try {
            var prototype = (Message) type.getMethod("getDefaultInstance").invoke(null);
            return prototype.getParserForType();
          } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException(type + " is not a generated message", exception);
          }
        }
      };

  public HrpcMessageConverter() {
    super(MEDIA_TYPE);
  }

  @Override
  protected boolean supports(Class<?> type) {
    return Message.class.isAssignableFrom(type);
  }

  /**
   * Reads a message of at most 64 KB. An empty body is a message too, one with only default values.
   *
   * @throws HrpcException if the body exceeds the limit
   * @throws HttpMessageNotReadableException if the body is not a message of the type
   */
  @Override
  protected Message readInternal(Class<? extends Message> type, HttpInputMessage request)
      throws IOException {
    var body = request.getBody().readNBytes(MAX_REQUEST_BYTES + 1);
    if (body.length > MAX_REQUEST_BYTES) {
      throw HrpcException.tooLarge("Request message exceeds 64 KB");
    }
    try {
      return PARSERS.get(type).parseFrom(body);
    } catch (InvalidProtocolBufferException malformed) {
      throw new HttpMessageNotReadableException("Malformed message", malformed, request);
    }
  }

  @Override
  protected void writeInternal(Message message, HttpOutputMessage response) throws IOException {
    message.writeTo(response.getBody());
  }

  @Override
  protected void addDefaultHeaders(
      HttpHeaders headers, Message message, @Nullable MediaType contentType) throws IOException {
    headers.set(VERSION_HEADER, VERSION);
    super.addDefaultHeaders(headers, message, contentType);
  }

  @Override
  protected Long getContentLength(Message message, @Nullable MediaType contentType) {
    return (long) message.getSerializedSize();
  }
}

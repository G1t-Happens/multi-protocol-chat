package io.github.g1thappens.chat.api.stream.grpc;

import io.github.g1thappens.chat.api.CurrentUser;
import io.github.g1thappens.chat.api.proto.v1.ChatRequest;
import io.github.g1thappens.chat.api.proto.v1.ChatResponse;
import io.github.g1thappens.chat.api.proto.v1.ChatStreamServiceGrpc;
import io.github.g1thappens.chat.api.proto.v1.SubscribeToRoomRequest;
import io.github.g1thappens.chat.api.proto.v1.SubscribeToRoomResponse;
import io.github.g1thappens.chat.api.rpc.ChatStreamProtoHandler;
import io.github.g1thappens.chat.api.rpc.GrpcStatuses;
import io.github.g1thappens.chat.api.stream.StreamMetrics;
import io.grpc.stub.StreamObserver;
import org.springframework.grpc.server.service.GrpcService;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

/**
 * {@code chat.v1.ChatStreamService} over gRPC: the feed of a room as a server stream and the chat
 * as a bidirectional stream. The streams themselves are in {@link ChatStreamProtoHandler}, this
 * service writes them to the calls.
 *
 * <p>Both streams end with {@code OK} on shutdown and with a status from {@link GrpcStatuses} when
 * they fail. Cancelling a call, also by its deadline, ends its subscriptions.
 */
@GrpcService
final class ChatStreamGrpcService extends ChatStreamServiceGrpc.ChatStreamServiceImplBase {

  private final ChatStreamProtoHandler handler;
  private final GrpcStatuses statuses;

  ChatStreamGrpcService(ChatStreamProtoHandler handler, GrpcStatuses statuses) {
    this.handler = handler;
    this.statuses = statuses;
  }

  @Override
  public void subscribeToRoom(
      SubscribeToRoomRequest request, StreamObserver<SubscribeToRoomResponse> responseObserver) {
    // fails before the stream starts
    var responses = handler.subscribeToRoom(request, StreamMetrics.Transport.GRPC);
    GrpcStreamBridge.write(responses, responseObserver, statuses.forCurrentCall());
  }

  @Override
  public StreamObserver<ChatRequest> chat(StreamObserver<ChatResponse> responseObserver) {
    var chat = handler.chat(CurrentUser.id(), StreamMetrics.Transport.GRPC);
    var requests = new Requests(chat);
    var responses = chat.responses().takeUntilOther(requests.completed());
    GrpcStreamBridge.write(responses, responseObserver, statuses.forCurrentCall());
    return requests;
  }

  /**
   * The request stream of one chat. gRPC delivers the requests one at a time and only asks for the
   * next one once a request is handled, so a client can't send faster than the server works. The
   * replies wait in the session's reply buffer, which ends the chat once a client leaves too many
   * of them unread.
   */
  private static final class Requests implements StreamObserver<ChatRequest> {

    private final ChatStreamProtoHandler.Chat chat;
    private final Sinks.Empty<Void> completed = Sinks.empty();

    Requests(ChatStreamProtoHandler.Chat chat) {
      this.chat = chat;
    }

    /** Completes when the client has sent its last request. */
    Mono<Void> completed() {
      return completed.asMono();
    }

    @Override
    public void onNext(ChatRequest request) {
      chat.handle(request);
    }

    @Override
    public void onError(Throwable cancelled) {
      // the client is gone, the cancellation already ended the response stream and the chat
    }

    @Override
    public void onCompleted() {
      completed.tryEmitEmpty(); // the chat ends and the call completes with OK
    }
  }
}

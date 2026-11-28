package io.github.g1thappens.chat.api.request.hrpc;

import io.github.g1thappens.chat.api.CurrentUser;
import io.github.g1thappens.chat.api.proto.v1.CreateRoomRequest;
import io.github.g1thappens.chat.api.proto.v1.GetMeRequest;
import io.github.g1thappens.chat.api.proto.v1.GetRoomRequest;
import io.github.g1thappens.chat.api.proto.v1.ListMessagesRequest;
import io.github.g1thappens.chat.api.proto.v1.ListMessagesResponse;
import io.github.g1thappens.chat.api.proto.v1.ListRoomsRequest;
import io.github.g1thappens.chat.api.proto.v1.ListRoomsResponse;
import io.github.g1thappens.chat.api.proto.v1.Message;
import io.github.g1thappens.chat.api.proto.v1.PostMessageRequest;
import io.github.g1thappens.chat.api.proto.v1.Room;
import io.github.g1thappens.chat.api.proto.v1.User;
import io.github.g1thappens.chat.api.rpc.ChatProtoHandler;
import io.github.g1thappens.chat.api.rpc.HrpcException;
import io.github.g1thappens.chat.api.rpc.HrpcMessageConverter;
import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code chat.v1.ChatService} over hRPC: every RPC is a {@code POST} to {@code
 * /chat.v1.ChatService/<Rpc>}, the same path as in gRPC, with the serialized request as body. The
 * calls themselves are in {@link ChatProtoHandler}; a failure leaves the method as an exception,
 * which {@link HrpcExceptionHandler} answers.
 *
 * <p>The mappings name neither a method nor a content type on purpose. Otherwise Spring MVC would
 * reject a request that doesn't match by itself, with problem details, since no handler of this
 * controller is chosen yet. Instead {@link HrpcRequestResolver} checks what a unary request needs
 * while reading it, so every answer below {@code /chat.v1.} is an hRPC one.
 */
@RestController
class HrpcChatController {

  private final ChatProtoHandler handler;

  HrpcChatController(ChatProtoHandler handler) {
    this.handler = handler;
  }

  @RequestMapping("/chat.v1.ChatService/GetMe")
  ResponseEntity<User> getMe(GetMeRequest request, Principal principal) {
    return respond(handler.getMe(CurrentUser.id(principal)));
  }

  @RequestMapping("/chat.v1.ChatService/ListRooms")
  ResponseEntity<ListRoomsResponse> listRooms(ListRoomsRequest request) {
    return respond(handler.listRooms(request));
  }

  @RequestMapping("/chat.v1.ChatService/CreateRoom")
  ResponseEntity<Room> createRoom(CreateRoomRequest request, Principal principal) {
    return respond(handler.createRoom(CurrentUser.id(principal), request));
  }

  @RequestMapping("/chat.v1.ChatService/GetRoom")
  ResponseEntity<Room> getRoom(GetRoomRequest request) {
    return respond(handler.getRoom(request));
  }

  @RequestMapping("/chat.v1.ChatService/ListMessages")
  ResponseEntity<ListMessagesResponse> listMessages(ListMessagesRequest request) {
    return respond(handler.listMessages(request));
  }

  @RequestMapping("/chat.v1.ChatService/PostMessage")
  ResponseEntity<Message> postMessage(PostMessageRequest request, Principal principal) {
    return respond(handler.postMessage(CurrentUser.id(principal), request));
  }

  /**
   * Any other path of the hRPC API names no RPC. The two streaming RPCs are WebSocket endpoints,
   * which Spring MVC checks before this controller.
   */
  @RequestMapping("/chat.v1.*/**")
  void unknownRpc(HttpServletRequest request) {
    throw HrpcException.notFound("No RPC at " + request.getRequestURI());
  }

  /**
   * The content type is set, not negotiated: whatever a client accepts, an hRPC call is answered as
   * {@code application/hrpc}.
   */
  private static <T> ResponseEntity<T> respond(T response) {
    return ResponseEntity.ok().contentType(HrpcMessageConverter.MEDIA_TYPE).body(response);
  }
}

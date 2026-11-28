package io.github.g1thappens.chat.api.request.rest;

import io.github.g1thappens.chat.service.model.StreamTicket;
import io.swagger.v3.oas.annotations.media.Schema;

record StreamTicketResponse(
    @Schema(description = "Pass as ?ticket= when opening a stream; valid once") String ticket,
    @Schema(description = "Lifetime of the ticket in seconds", example = "30") long expiresIn) {

  static StreamTicketResponse from(StreamTicket ticket) {
    return new StreamTicketResponse(ticket.value(), ticket.expiresIn().toSeconds());
  }

  @Override
  public String toString() {
    return "StreamTicketResponse[ticket=***, expiresIn=%d]".formatted(expiresIn);
  }
}

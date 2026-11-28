package io.github.g1thappens.chat.api.request.rest;

import io.github.g1thappens.chat.service.model.Limits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record CreateRoomRequest(@NotBlank @Size(min = 1, max = Limits.ROOM_NAME_MAX) String name) {}

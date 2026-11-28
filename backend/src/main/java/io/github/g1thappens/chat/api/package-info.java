/**
 * Protocol adapters. Each one only translates between its wire format and the service layer and
 * makes no decisions. This package holds what they share: error codes, the current user, IDs that
 * arrive as text, problem details for the HTTP-based protocols and the JSON form of a message.
 */
@NullMarked
package io.github.g1thappens.chat.api;

import org.jspecify.annotations.NullMarked;

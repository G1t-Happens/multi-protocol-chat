/**
 * What the Protobuf-based protocols share. gRPC and hRPC serve the same contract, {@code
 * chat.proto}, so its calls and streams exist only once, as functions from request to response
 * messages, along with the mapping to the service layer and the classification of failures.
 *
 * <p>Each protocol gives a failure its own form, and that also exists once: {@link
 * io.github.g1thappens.chat.api.rpc.GrpcStatuses} for gRPC, {@link
 * io.github.g1thappens.chat.api.rpc.HrpcErrors} for the calls and streams of hRPC.
 */
@NullMarked
package io.github.g1thappens.chat.api.rpc;

import org.jspecify.annotations.NullMarked;

/**
 * GraphQL on {@code /graphql}, one endpoint where the client picks the fields it needs. The
 * contract is {@code schema.graphqls}. The views of the service layer are its data; the controllers
 * only resolve what a view doesn't carry in the form of the schema: references to other objects
 * (loaded in batches), pages (as Relay connections) and instants, which the {@code DateTime} scalar
 * takes as {@code OffsetDateTime}.
 */
@NullMarked
package io.github.g1thappens.chat.api.request.graphql;

import org.jspecify.annotations.NullMarked;

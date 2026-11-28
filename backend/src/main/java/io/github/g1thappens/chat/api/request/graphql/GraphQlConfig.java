package io.github.g1thappens.chat.api.request.graphql;

import graphql.ExecutionResult;
import graphql.analysis.FieldComplexityEnvironment;
import graphql.analysis.MaxQueryComplexityInstrumentation;
import graphql.analysis.MaxQueryDepthInstrumentation;
import graphql.execution.ExecutionContext;
import graphql.execution.SubscriptionExecutionStrategy;
import graphql.execution.instrumentation.InstrumentationContext;
import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.SimpleInstrumentationContext;
import graphql.execution.instrumentation.parameters.InstrumentationExecuteOperationParameters;
import graphql.introspection.GoodFaithIntrospection;
import graphql.language.Field;
import graphql.scalars.ExtendedScalars;
import graphql.schema.GraphQLTypeUtil;
import io.github.g1thappens.chat.service.model.CursorPage;
import io.github.g1thappens.chat.service.model.Limits;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.graphql.autoconfigure.GraphQlSourceBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.graphql.data.pagination.ConnectionFieldTypeVisitor;
import org.springframework.graphql.execution.RuntimeWiringConfigurer;
import org.springframework.graphql.execution.SubscriptionExceptionResolver;
import org.springframework.graphql.server.WebGraphQlInterceptor;
import org.springframework.graphql.server.support.AuthenticationExtractor;
import org.springframework.graphql.server.support.BearerTokenAuthenticationExtractor;
import org.springframework.graphql.server.webmvc.AuthenticationWebSocketInterceptor;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.AuthenticationManager;
import reactor.core.publisher.Mono;

/** What the GraphQL API needs besides the controllers: scalars, connections, limits, security. */
@Configuration(proxyBeanMethods = false)
class GraphQlConfig {

  /** Deepest field nesting of a request. */
  static final int MAX_QUERY_DEPTH = 8;

  /**
   * Most objects a request may ask for, counted by {@link #objectsRequested}. A full page of 100
   * items with four objects each fits, a page of rooms with a page of messages per room doesn't.
   */
  static final int MAX_QUERY_COMPLEXITY = 600;

  /** Scalars of the schema that GraphQL itself doesn't have. */
  @Bean
  RuntimeWiringConfigurer scalars() {
    return wiring -> wiring.scalar(ExtendedScalars.DateTime).scalar(ExtendedScalars.GraphQLLong);
  }

  /**
   * Lets the connection fields return a {@link CursorPage}. Boot only registers such a visitor for
   * Spring Data pages, and that one fails on pages it doesn't know. So this visitor goes first: it
   * wraps the controller method and hands on a finished connection, which later visitors leave as
   * it is.
   */
  @Bean
  @Order(Ordered.HIGHEST_PRECEDENCE)
  GraphQlSourceBuilderCustomizer cursorPageConnections() {
    var visitor = ConnectionFieldTypeVisitor.create(List.of(new CursorPageConnectionAdapter()));
    return source -> source.typeVisitors(List.of(visitor));
  }

  /**
   * Keeps graphql-java's own messages (e.g. for invalid syntax) in English like everything else,
   * instead of following the client's {@code Accept-Language}. The English texts are the base
   * bundles, which only {@link Locale#ROOT} selects; {@link Locale#ENGLISH} has no bundle and would
   * fall back to the server locale.
   */
  @Bean
  WebGraphQlInterceptor englishMessages() {
    return (request, chain) -> {
      request.configureExecutionInput((input, builder) -> builder.locale(Locale.ROOT).build());
      return chain.next(request);
    };
  }

  /**
   * Delivers subscription events in the order of their source. graphql-java resolves several events
   * at once and by default sends each one as soon as it's complete. Author and room are loaded in
   * batches, so one message could overtake another, but a stream promises the order of {@code seq}.
   */
  @Bean
  WebGraphQlInterceptor orderedSubscriptionEvents() {
    return (request, chain) -> {
      request.configureExecutionInput((input, builder) ->
          builder
              .graphQLContext(context ->
                  context.of(SubscriptionExecutionStrategy.KEEP_SUBSCRIPTION_EVENTS_ORDERED, true))
              .build());
      return chain.next(request);
    };
  }

  /**
   * Rejects requests nested deeper than {@value #MAX_QUERY_DEPTH} fields before they run.
   * Introspection is exempt, see {@link #isIntrospection}.
   */
  @Bean
  MaxQueryDepthInstrumentation maxQueryDepth() {
    return new MaxQueryDepthInstrumentation(MAX_QUERY_DEPTH) {
      @Override
      public InstrumentationContext<ExecutionResult> beginExecuteOperation(
          InstrumentationExecuteOperationParameters parameters,
          @Nullable InstrumentationState state) {
        return isIntrospection(parameters.getExecutionContext())
            ? SimpleInstrumentationContext.noOp()
            : super.beginExecuteOperation(parameters, state);
      }
    };
  }

  /**
   * Rejects requests for more than {@value #MAX_QUERY_COMPLEXITY} objects before they run. Messages
   * are loaded room by room, so this limit keeps a request for many rooms with many messages from
   * running hundreds of queries. Introspection is exempt, see {@link #isIntrospection}.
   */
  @Bean
  MaxQueryComplexityInstrumentation maxQueryComplexity() {
    return new MaxQueryComplexityInstrumentation(
        MAX_QUERY_COMPLEXITY, GraphQlConfig::objectsRequested) {
      @Override
      public InstrumentationContext<ExecutionResult> beginExecuteOperation(
          InstrumentationExecuteOperationParameters parameters,
          @Nullable InstrumentationState state) {
        return isIntrospection(parameters.getExecutionContext())
            ? SimpleInstrumentationContext.noOp()
            : super.beginExecuteOperation(parameters, state);
      }
    };
  }

  /**
   * Whether an operation only asks for the schema, like GraphiQL does on startup. Its depth follows
   * the nesting of types, not of data: GraphiQL's introspection query is 15 fields deep.
   * graphql-java limits such queries itself ({@link GoodFaithIntrospection}) and refuses them
   * outside the dev profile.
   */
  static boolean isIntrospection(ExecutionContext execution) {
    return execution.getOperationDefinition().getSelectionSet().getSelections().stream()
        .allMatch(
            selection -> selection instanceof Field field && field.getName().startsWith("__"));
  }

  /** A failed subscription stream ends with an error in the same form as a failed field. */
  @Bean
  SubscriptionExceptionResolver subscriptionExceptionResolver(GraphQlExceptionResolver resolver) {
    var streamFailures =
        SubscriptionExceptionResolver.forSingleError(resolver::resolveStreamFailure);
    streamFailures.setThreadLocalContextAware(true); // like for fields, for the request ID
    return streamFailures;
  }

  /**
   * Authenticates a WebSocket connection with the access token from its {@code connection_init},
   * {@code {"Authorization": "Bearer <token>"}}, using the shared authentication manager. The
   * handshake itself is open because browsers can't set headers on it.
   *
   * <p>A connection without a token is refused like one with an invalid token. Spring for GraphQL
   * alone would accept it and run its requests without a user.
   */
  @Bean
  AuthenticationWebSocketInterceptor webSocketAuthentication(
      AuthenticationManager authenticationManager) {
    var bearerToken = new BearerTokenAuthenticationExtractor();
    AuthenticationExtractor requiredBearerToken =
        payload ->
            bearerToken
                .getAuthentication(payload)
                .switchIfEmpty(
                    Mono.error(() ->
                        new AuthenticationCredentialsNotFoundException(
                            "connection_init carries no access token")));
    return new AuthenticationWebSocketInterceptor(requiredBearerToken, authenticationManager);
  }

  /**
   * The cost of a field is the number of objects it can return: 1 for an object, nothing for a
   * scalar, and a field with a page size counts its content once per item of the page.
   */
  static int objectsRequested(FieldComplexityEnvironment field, int childComplexity) {
    var self = GraphQLTypeUtil.isLeaf(field.getFieldDefinition().getType()) ? 0 : 1;
    // a page size above the maximum fails at runtime anyway, so it doesn't need to count for more
    var pageSize =
        field.getArguments().get("first") instanceof Integer first
            ? Math.clamp(first, 0, Limits.PAGE_SIZE_MAX)
            : 1;
    return self + pageSize * childComplexity;
  }
}

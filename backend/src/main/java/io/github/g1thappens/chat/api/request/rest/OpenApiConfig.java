package io.github.g1thappens.chat.api.request.rest;

import io.github.g1thappens.chat.api.ErrorCode;
import io.github.g1thappens.chat.api.ProblemDetailsFactory;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI 3.1 document of the REST API, generated from the code and served only in the dev profile.
 * Every error response is documented as problem details with an example.
 */
@Configuration(proxyBeanMethods = false)
class OpenApiConfig {

  private static final String BEARER = "bearer";
  private static final String PROBLEM_SCHEMA = "Problem";

  @Bean
  OpenAPI openApi() {
    return new OpenAPI()
        .info(
            new Info()
                .title("Chat Showcase API")
                .version("v1")
                .description("Users, rooms and messages over REST."))
        .components(
            new Components()
                .addSecuritySchemes(
                    BEARER,
                    new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")
                        .description("Access token from POST /api/v1/auth/login"))
                .addSecuritySchemes(
                    "streamTicket",
                    new SecurityScheme()
                        .type(SecurityScheme.Type.APIKEY)
                        .in(SecurityScheme.In.QUERY)
                        .name("ticket")
                        .description(
                            "One-time ticket from POST /api/v1/auth/stream-tickets, for browsers"
                                + " that cannot send headers when opening a stream")))
        .addSecurityItem(new SecurityRequirement().addList(BEARER));
  }

  /**
   * Derives the error responses of each operation from what it can fail on. The schema is added
   * here too because springdoc drops component schemas that no path references yet.
   */
  @Bean
  OpenApiCustomizer problemResponses() {
    return openApi -> {
      openApi.getComponents().addSchemas(PROBLEM_SCHEMA, problemSchema());
      openApi
          .getPaths()
          .forEach((path, item) ->
              item.readOperations().forEach(operation -> addProblemResponses(path, operation)));
    };
  }

  private static void addProblemResponses(String path, Operation operation) {
    var responses = operation.getResponses();
    var parameters = Objects.requireNonNullElse(operation.getParameters(), List.<Parameter>of());
    var hasBody = operation.getRequestBody() != null;
    if (hasBody || !parameters.isEmpty()) {
      responses.computeIfAbsent("400", status -> new ApiResponse().description("Invalid input"));
    }
    var security = operation.getSecurity(); // public operations declare an empty requirement
    if (security == null || !security.isEmpty()) {
      responses.computeIfAbsent(
          "401", status -> new ApiResponse().description("A valid access token is required"));
    }
    if (parameters.stream().anyMatch(parameter -> "path".equals(parameter.getIn()))) {
      responses.computeIfAbsent(
          "404", status -> new ApiResponse().description("The resource does not exist"));
    }
    if (responses.containsKey("201")) {
      responses.computeIfAbsent(
          "409",
          status -> new ApiResponse().description("Contradicts existing data, e.g. a taken name"));
    }
    if (hasBody) {
      responses.computeIfAbsent(
          "413", status -> new ApiResponse().description("Request body exceeds the size limits"));
    }
    responses.forEach((status, response) ->
        codeOf(status)
            .ifPresent(code ->
                response.setContent(problemContent(code, response.getDescription(), path))));
  }

  private static Optional<ErrorCode> codeOf(String status) {
    return Arrays.stream(ErrorCode.values())
        .filter(code -> String.valueOf(ProblemDetailsFactory.statusOf(code).value()).equals(status))
        .findFirst();
  }

  private static Content problemContent(ErrorCode code, String detail, String path) {
    var status = ProblemDetailsFactory.statusOf(code);
    var example = new LinkedHashMap<String, Object>(); // no type, absent means about:blank
    example.put("title", status.getReasonPhrase());
    example.put("status", status.value());
    example.put("detail", detail);
    example.put("instance", path);
    example.put("code", code.value());
    example.put("requestId", "4bf92f3577b34da6a3ce929d0e0e4736");
    if (code == ErrorCode.INVALID_ARGUMENT) {
      example.put("errors", List.of(Map.of("field", "text", "detail", "must not be blank")));
    }
    return new Content()
        .addMediaType(
            org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON_VALUE,
            new MediaType()
                .schema(new Schema<>().$ref("#/components/schemas/" + PROBLEM_SCHEMA))
                .example(example));
  }

  private static Schema<?> problemSchema() {
    var violation =
        new ObjectSchema()
            .addProperty("field", new StringSchema())
            .addProperty("detail", new StringSchema());
    return new ObjectSchema()
        .description("Problem details (RFC 9457) with the error code shared by all protocols")
        .addProperty("type", new StringSchema().format("uri-reference"))
        .addProperty("title", new StringSchema())
        .addProperty("status", new IntegerSchema())
        .addProperty("detail", new StringSchema())
        .addProperty("instance", new StringSchema().format("uri-reference"))
        .addProperty(
            "code",
            new StringSchema()
                ._enum(Arrays.stream(ErrorCode.values()).map(ErrorCode::value).toList()))
        .addProperty(
            "requestId", new StringSchema().description("W3C trace ID of the failed request"))
        .addProperty(
            "errors", new ArraySchema().items(violation).description("Only for invalid_argument"));
  }
}

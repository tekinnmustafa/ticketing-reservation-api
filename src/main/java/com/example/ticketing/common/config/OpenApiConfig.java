package com.example.ticketing.common.config;

import com.example.ticketing.common.error.ErrorCode;
import com.example.ticketing.common.security.CurrentUser;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.util.Arrays;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Describes what springdoc cannot see in the controllers: how to authenticate and what errors look like. */
@Configuration(proxyBeanMethods = false)
public class OpenApiConfig {

    private static final String BEARER_TOKEN = "bearerToken";
    private static final String PROBLEM = "Problem";

    static {
        // Comes from the access token, so clients must not see it as a parameter
        SpringDocUtils.getConfig().addRequestWrapperToIgnore(CurrentUser.class);
    }

    @Bean
    public OpenAPI openApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Ticketing & Reservation API")
                        .version("1.0")
                        .description("Organizers publish events, customers reserve seats. Log in with "
                                + "`POST /api/auth/login` and send the access token as a bearer token."))
                .components(new Components()
                        .addSecuritySchemes(
                                BEARER_TOKEN,
                                new SecurityScheme()
                                        .type(SecurityScheme.Type.HTTP)
                                        .scheme("bearer")
                                        .bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_TOKEN));
    }

    /**
     * All errors have the same format, so they are described once for every operation. The schema is added here and not
     * above, because springdoc removes schemas that no controller refers to.
     */
    @Bean
    public OpenApiCustomizer errorResponses() {
        ApiResponse error = new ApiResponse()
                .description("Any error. Clients should decide by `code`, not by `detail`.")
                .content(new Content()
                        .addMediaType(
                                "application/problem+json",
                                new MediaType().schema(new Schema<>().$ref(PROBLEM))));
        return openApi -> {
            openApi.getComponents().addSchemas(PROBLEM, problemSchema());
            openApi.getPaths().values().stream()
                    .flatMap(path -> path.readOperations().stream())
                    .forEach(operation -> operation.getResponses().addApiResponse(ApiResponses.DEFAULT, error));
        };
    }

    private static Schema<?> problemSchema() {
        StringSchema code = new StringSchema();
        Arrays.stream(ErrorCode.values()).map(Enum::name).forEach(code::addEnumItem);
        ArraySchema errors = new ArraySchema();
        errors.setDescription("Only for VALIDATION_FAILED");
        errors.setItems(new ObjectSchema()
                .addProperty("field", new StringSchema())
                .addProperty("message", new StringSchema()));
        return new ObjectSchema()
                .description("RFC 9457 problem details, extended by `code` and `errors`")
                .addProperty("title", new StringSchema())
                .addProperty("status", new IntegerSchema())
                .addProperty("detail", new StringSchema().description("For humans; may change at any time"))
                .addProperty("code", code)
                .addProperty("errors", errors);
    }
}

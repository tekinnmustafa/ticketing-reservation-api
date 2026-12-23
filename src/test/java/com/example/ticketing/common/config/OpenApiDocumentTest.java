package com.example.ticketing.common.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.ticketing.support.IntegrationTest;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

/** Keeps the document in the repository identical to the API. Update it with {@code -Dopenapi.update=true}. */
@IntegrationTest
class OpenApiDocumentTest {

    private static final Path DOCUMENT = Path.of("docs", "openapi.yaml");
    private static final Pattern SCHEMA_REFERENCE = Pattern.compile("#/components/schemas/(\\w+)");

    @Autowired
    private MockMvc mvc;

    @Test
    void everyReferencedSchemaExists() throws Exception {
        String current = currentDocument();

        assertThat(SCHEMA_REFERENCE.matcher(current).results().map(match -> match.group(1)))
                .contains("Problem", "ReservationResponse")
                .allSatisfy(name -> assertThat(current).contains("\n    " + name + ":\n"));
    }

    @Test
    void theCommittedDocumentIsUpToDate() throws Exception {
        String current = currentDocument();

        if (Boolean.getBoolean("openapi.update")) {
            Files.writeString(DOCUMENT, current);
        }

        assertThat(DOCUMENT).content().isEqualToNormalizingNewlines(current);
    }

    private String currentDocument() throws Exception {
        return mvc.perform(get("http://localhost:8080/v3/api-docs.yaml"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
    }
}

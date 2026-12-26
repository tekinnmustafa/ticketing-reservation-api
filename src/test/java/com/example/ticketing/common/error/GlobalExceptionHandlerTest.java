package com.example.ticketing.common.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import java.sql.SQLException;
import org.hibernate.HibernateException;
import org.hibernate.TransactionException;
import org.hibernate.exception.GenericJDBCException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

class GlobalExceptionHandlerTest {

    private final MeterRegistry meters = new SimpleMeterRegistry();

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new FailingController())
            .setControllerAdvice(new GlobalExceptionHandler(meters))
            .build();

    @Test
    void mapsNotFoundTo404() throws Exception {
        mvc.perform(get("/not-found"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"))
                .andExpect(jsonPath("$.detail").value("Event not found"));
    }

    @Test
    void mapsConflictTo409() throws Exception {
        mvc.perform(get("/conflict"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EVENT_ALREADY_PUBLISHED"));
    }

    @Test
    void hidesTheCauseOfUnexpectedErrors() throws Exception {
        mvc.perform(get("/unexpected"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(content().string(not(containsString("secret"))));
    }

    /** What Spring reports when the connection breaks, and when PostgreSQL closes it before shutting down. */
    @ParameterizedTest
    @ValueSource(strings = {"/connection-lost", "/connection-closed-by-postgres"})
    void asksToTryAgainWhenTheConnectionWasLost(String path) throws Exception {
        mvc.perform(get(path))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "5"))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("TEMPORARILY_UNAVAILABLE"))
                .andExpect(content().string(not(containsString("JDBC"))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/database-error", "/sql-error", "/sql-error-without-state"})
    void doesNotAskToTryAgainAfterOtherDatabaseErrors(String path) throws Exception {
        mvc.perform(get(path))
                .andExpect(status().isInternalServerError())
                .andExpect(header().doesNotExist(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(content().string(not(containsString("secret"))));
    }

    @Test
    void listsInvalidBodyFields() throws Exception {
        mvc.perform(post("/body").contentType(MediaType.APPLICATION_JSON).content("{\"title\": \" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("title"));
    }

    @Test
    void listsInvalidParameters() throws Exception {
        mvc.perform(get("/param").param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("size"));
    }

    @Test
    void addsACodeToErrorsRaisedBySpring() throws Exception {
        mvc.perform(post("/body").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(get("/body"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void countsEveryErrorOnceByItsCode() throws Exception {
        mvc.perform(get("/not-found"));
        mvc.perform(get("/unexpected"));
        mvc.perform(post("/body").contentType(MediaType.APPLICATION_JSON).content("{\"title\": \" \"}"));
        mvc.perform(get("/param").param("size", "101"));
        mvc.perform(post("/body").contentType(MediaType.APPLICATION_JSON).content("{not json"));

        assertThat(meters.find("ticketing.errors").counters())
                .extracting(counter -> counter.getId().getTag("code"), Counter::count)
                .containsExactlyInAnyOrder(
                        tuple("RESOURCE_NOT_FOUND", 1.0),
                        tuple("INTERNAL_ERROR", 1.0),
                        tuple("VALIDATION_FAILED", 2.0),
                        tuple("INVALID_REQUEST", 1.0));
    }

    record Body(@NotBlank String title) {}

    @RestController
    static class FailingController {

        @GetMapping("/not-found")
        void notFound() {
            throw new NotFoundException("Event not found");
        }

        @GetMapping("/conflict")
        void conflict() {
            throw new ConflictException(ErrorCode.EVENT_ALREADY_PUBLISHED, "Event is already published");
        }

        @GetMapping("/unexpected")
        void unexpected() {
            throw new IllegalStateException("secret internal detail");
        }

        @GetMapping("/connection-lost")
        void connectionLost() {
            throw new JpaSystemException(new TransactionException(
                    "Unable to rollback against JDBC Connection", new SQLException("Connection is closed")));
        }

        @GetMapping("/connection-closed-by-postgres")
        void connectionClosedByPostgres() {
            throw sqlError("57P01");
        }

        @GetMapping("/sql-error")
        void sqlError() {
            throw sqlError("22012");
        }

        @GetMapping("/sql-error-without-state")
        void sqlErrorWithoutState() {
            throw sqlError(null);
        }

        @GetMapping("/database-error")
        void databaseError() {
            throw new JpaSystemException(new HibernateException("secret internal detail"));
        }

        private static JpaSystemException sqlError(String sqlState) {
            return new JpaSystemException(new GenericJDBCException(
                    "JDBC exception executing SQL", new SQLException("secret internal detail", sqlState)));
        }

        @PostMapping("/body")
        void body(@Valid @RequestBody Body body) {
            // Only reached when validation passes
        }

        @GetMapping("/param")
        void param(@RequestParam @Max(100) int size) {
            // Only reached when validation passes
        }
    }
}

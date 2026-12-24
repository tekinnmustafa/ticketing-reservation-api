package com.example.ticketing.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.ticketing.support.IntegrationTest;
import com.example.ticketing.support.TestUsers;
import com.example.ticketing.user.Role;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * All requests are sent without a token. The search finds the events of everybody, so this class needs a database that
 * no other test uses. Its property has no meaning except that it prevents sharing the application context.
 */
@IntegrationTest
@TestPropertySource(properties = "test.own-database=public-event-search")
class PublicEventSearchTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private EventRepository events;

    @Autowired
    private TestUsers testUsers;

    private UUID ownerId;

    @BeforeEach
    void createEvents() {
        events.deleteAll();
        ownerId = testUsers.create(Role.ORGANIZER).id();
        save("INDIE Night", "Kadıköy Sahne", "2030-01-10T18:00:00Z", true);
        save("Jazz 100% Live", "City Hall", "2030-02-10T18:00:00Z", true);
        save("Opera", "Indigo Hall", "2030-03-10T18:00:00Z", true);
        save("Secret Draft", "City Hall", "2030-02-01T18:00:00Z", false);
    }

    @Test
    void returnsOnlyPublishedEventsInOrderOfTheirStart() throws Exception {
        assertThat(titles(search())).containsExactly("INDIE Night", "Jazz 100% Live", "Opera");
        assertThat(titles(search().param("q", "secret"))).isEmpty();
    }

    @Test
    void hidesInternalFields() throws Exception {
        mvc.perform(search())
                .andExpect(jsonPath("$.items[0].id").exists())
                .andExpect(jsonPath("$.items[0].ownerId").doesNotExist())
                .andExpect(jsonPath("$.items[0].version").doesNotExist());
    }

    @Test
    void filtersByStartIncludingTheLimits() throws Exception {
        assertThat(titles(search().param("from", "2030-02-10T18:00:00Z")))
                .containsExactly("Jazz 100% Live", "Opera");
        assertThat(titles(search().param("to", "2030-02-10T18:00:00Z")))
                .containsExactly("INDIE Night", "Jazz 100% Live");
        assertThat(titles(search().param("from", "2030-02-01T00:00:00Z").param("to", "2030-02-28T00:00:00Z")))
                .containsExactly("Jazz 100% Live");
    }

    @ParameterizedTest(name = "\"{0}\" finds {1} event(s)")
    @CsvSource({
        "indie,         1", // title, different case
        "INDI,          2", // title of one event, venue of another
        "'  jazz  ',    1", // surrounding spaces
        "'',            3", // no filter
        "100%,          1", // % is an ordinary character ...
        "1%0,           0", // ... and not a wildcard
        "_,             0", // the same applies to _
        "\\,            0",
        "'\" or 1=1 --', 0",
        "kadıköy,       1",
    })
    void searchesTitleAndVenueForLiteralText(String text, int expectedMatches) throws Exception {
        assertThat(titles(search().param("q", text))).hasSize(expectedMatches);
    }

    @Test
    void combinesAllFilters() throws Exception {
        assertThat(titles(search().param("q", "indi").param("from", "2030-02-01T00:00:00Z")))
                .containsExactly("Opera");
    }

    @Test
    void acceptsTheSameStartAsBothLimits() throws Exception {
        assertThat(titles(search().param("from", "2030-02-10T18:00:00Z").param("to", "2030-02-10T18:00:00Z")))
                .containsExactly("Jazz 100% Live");
    }

    @Test
    void acceptsEveryYearWithFourDigits() throws Exception {
        assertThat(titles(search().param("from", "0000-01-01T00:00:00Z").param("to", "9999-12-31T23:59:59.999999Z")))
                .hasSize(3);
    }

    @ParameterizedTest
    @CsvSource({
        "from, tomorrow",
        "from, +10000-01-01T00:00:00Z",
        "to,   -0001-12-31T23:59:59Z",
        "q,    null\0character",
    })
    void rejectsUnusableValues(String parameter, String value) throws Exception {
        assertRejected(parameter, search().param(parameter, value));
    }

    /** Otherwise the empty result would look as if there were no events. */
    @Test
    void rejectsLimitsInTheWrongOrder() throws Exception {
        assertRejected("to", search().param("from", "2030-03-01T00:00:00Z").param("to", "2030-02-01T00:00:00Z"));
    }

    @Test
    void ignoresAnUnusableToken() throws Exception {
        mvc.perform(search().header("Authorization", "Bearer expired")).andExpect(status().isOk());
    }

    private void assertRejected(String field, MockHttpServletRequestBuilder request) throws Exception {
        mvc.perform(request)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value(field));
    }

    private static MockHttpServletRequestBuilder search() {
        return get("/api/events/public");
    }

    private List<String> titles(MockHttpServletRequestBuilder request) throws Exception {
        String json = mvc.perform(request)
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        return JsonPath.read(json, "$.items[*].title");
    }

    private void save(String title, String venue, String startsAt, boolean published) {
        Instant start = Instant.parse(startsAt);
        Event event = new Event(ownerId, title, venue, start, start.plus(Duration.ofHours(2)), 100);
        if (published) {
            event.publish(start.minus(Duration.ofDays(1)));
        }
        events.save(event);
    }
}

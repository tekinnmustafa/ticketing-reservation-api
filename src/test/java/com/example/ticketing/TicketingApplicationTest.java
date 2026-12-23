package com.example.ticketing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.ticketing.support.IntegrationTest;
import java.net.InetAddress;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
class TicketingApplicationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private Environment environment;

    /** The demo users have passwords that everybody can read in the repository. */
    @Test
    void isOnlyReachableFromTheSameComputerByDefault() {
        assertThat(environment.getProperty("server.address", InetAddress.class))
                .isNotNull()
                .matches(InetAddress::isLoopbackAddress);
    }

    @Test
    void reportsItsHealthToEveryone() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void answersUnknownPathsInTheCommonErrorFormat() throws Exception {
        mvc.perform(get("/api/unknown").with(jwt()))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }
}

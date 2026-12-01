package com.bidtakeoff.extraction;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.bidtakeoff.extraction.support.IntegrationTest;

@IntegrationTest
class PingControllerTest {

    @Autowired
    WebApplicationContext context;

    @MockitoBean
    RabbitTemplate rabbit;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void rejectsARequestWithNoToken() throws Exception {
        mvc.perform(get("/api/extraction/ping")).andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsAValidTokenThatLacksTheEstimatorRole() throws Exception {
        mvc.perform(get("/api/extraction/ping").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_viewer"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void answersAnEstimatorAndSaysWhichServiceReplied() throws Exception {
        mvc.perform(get("/api/extraction/ping").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_estimator"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.service").value("extraction-service"))
                .andExpect(jsonPath("$.roles[0]").value("ROLE_estimator"));
    }

    @Test
    void healthNeedsNoToken() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }
}

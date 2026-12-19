package com.ratelimiter.demo.order;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
class OrdersHttpTest {

    private static final String REQUEST_ID = "550e8400-e29b-41d4-a716-446655440000";

    private static final Pattern UUID_PATTERN = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private OrderStore orderStore;

    @BeforeEach
    void resetStore() {
        orderStore.clear();
    }

    @Test
    void createThenReadWithoutAnApiKey() throws Exception {
        mvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Client-Id", "7")
                        .header("X-Request-Id", REQUEST_ID)
                        .content("{\"sku\":\"WIDGET\",\"quantity\":1}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Request-Id", REQUEST_ID))
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.clientId").value(7))
                .andExpect(jsonPath("$.sku").value("WIDGET"));

        MvcResult fetched = mvc.perform(get("/api/orders/1").header("X-Request-Id", REQUEST_ID))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Request-Id", REQUEST_ID))
                .andExpect(jsonPath("$.sku").value("WIDGET"))
                .andReturn();
        Instant.parse(com.jayway.jsonpath.JsonPath.read(fetched.getResponse().getContentAsString(), "$.createdAt"));

        mvc.perform(get("/api/orders"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(1));
    }

    @Test
    void invalidClientIdKeepsAValidRequestId() throws Exception {
        mvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Client-Id", "abc")
                        .header("X-Request-Id", REQUEST_ID)
                        .content("{\"sku\":\"WIDGET\",\"quantity\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("X-Request-Id", REQUEST_ID))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.requestId").value(REQUEST_ID))
                .andExpect(jsonPath("$.errors[0].field").value("X-Client-Id"));
    }

    @Test
    void malformedRequestIdIsReplaced() throws Exception {
        MvcResult result = mvc.perform(get("/api/orders").header("X-Request-Id", "not-a-uuid"))
                .andExpect(status().isOk())
                .andReturn();

        String echoed = result.getResponse().getHeader("X-Request-Id");
        assertNotEquals("not-a-uuid", echoed);
        assertTrue(UUID_PATTERN.matcher(echoed).matches());
    }
}

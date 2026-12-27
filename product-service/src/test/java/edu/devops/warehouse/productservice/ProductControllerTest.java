package edu.devops.warehouse.productservice;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ProductControllerTest {
    @Test
    void listsProductsAndRejectsBlankSku() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString())).thenReturn(List.of(Map.of("id", 1, "sku", "SKU-1")));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new ProductController(jdbc))
                .addFilters(new edu.devops.warehouse.common.CorrelationFilter())
                .setControllerAdvice(new edu.devops.warehouse.common.ApiErrors()).build();
        mvc.perform(get("/api/products")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].sku").value("SKU-1"));
        mvc.perform(post("/api/products").contentType("application/json")
                        .content("{\"sku\":\"  \",\"name\":\"Bad\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.correlationId").exists());
    }
}

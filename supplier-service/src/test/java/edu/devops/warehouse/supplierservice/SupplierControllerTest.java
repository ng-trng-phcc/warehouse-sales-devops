package edu.devops.warehouse.supplierservice;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class SupplierControllerTest {
    @Test
    void listsSuppliers() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString())).thenReturn(List.of(Map.of("id", 1, "code", "SUP-ACME")));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new SupplierController(jdbc)).build();
        mvc.perform(get("/api/suppliers")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].code").value("SUP-ACME"));
    }
}

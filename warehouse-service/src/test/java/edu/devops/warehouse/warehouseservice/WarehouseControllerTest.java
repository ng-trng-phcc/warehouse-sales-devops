package edu.devops.warehouse.warehouseservice;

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

class WarehouseControllerTest {
    @Test
    void returnsCapacityMetadataForLocation() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), anyLong())).thenReturn(List.of(Map.of(
                "id", 1, "code", "A-01", "warehouse_id", 1, "capacity_units", 100, "active", true)));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new WarehouseController(jdbc))
                .setControllerAdvice(new edu.devops.warehouse.common.ApiErrors()).build();
        mvc.perform(get("/api/locations/1/capacity"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.capacityUnits").value(100))
                .andExpect(jsonPath("$.warehouseId").value(1));
    }
}

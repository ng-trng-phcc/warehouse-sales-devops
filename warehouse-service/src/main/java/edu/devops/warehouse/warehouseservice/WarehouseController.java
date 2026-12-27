package edu.devops.warehouse.warehouseservice;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.web.bind.annotation.*;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

@RestController
@RequestMapping("/api")
public class WarehouseController {
    private static final Logger log = LoggerFactory.getLogger(WarehouseController.class);
    private final JdbcTemplate jdbc;
    public WarehouseController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record WarehouseRequest(String code, String name, String address) {}
    public record LocationRequest(Long warehouseId, String code, String name, Integer capacityUnits) {}

    @GetMapping("/warehouses")
    public List<Map<String, Object>> warehouses() {
        return jdbc.queryForList("SELECT * FROM warehouses ORDER BY id");
    }

    @GetMapping("/warehouses/{id}")
    public Map<String, Object> warehouse(@PathVariable long id) {
        return jdbc.queryForList("SELECT * FROM warehouses WHERE id = ?", id).stream().findFirst()
                .orElseThrow(() -> new NoSuchElementException("Warehouse not found: " + id));
    }

    @PostMapping("/warehouses")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createWarehouse(@RequestBody WarehouseRequest req) {
        require(req.code(), req.name());
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO warehouses (code, name, address) VALUES (?, ?, ?)", Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, req.code().trim());
            ps.setString(2, req.name().trim());
            ps.setString(3, req.address());
            return ps;
        }, kh);
        log.info("Created warehouse {}", req.code());
        return warehouse(kh.getKey().longValue());
    }

    @GetMapping("/locations")
    public List<Map<String, Object>> locations(@RequestParam(required = false) Long warehouseId) {
        return warehouseId == null
                ? jdbc.queryForList("SELECT l.*, w.code AS warehouse_code FROM storage_locations l JOIN warehouses w ON w.id = l.warehouse_id ORDER BY l.id")
                : jdbc.queryForList("SELECT l.*, w.code AS warehouse_code FROM storage_locations l JOIN warehouses w ON w.id = l.warehouse_id WHERE l.warehouse_id = ? ORDER BY l.id", warehouseId);
    }

    @GetMapping("/locations/{id}")
    public Map<String, Object> location(@PathVariable long id) {
        return jdbc.queryForList("SELECT * FROM storage_locations WHERE id = ?", id).stream().findFirst()
                .orElseThrow(() -> new NoSuchElementException("Location not found: " + id));
    }

    @GetMapping("/locations/{id}/capacity")
    public Map<String, Object> capacity(@PathVariable long id) {
        Map<String, Object> loc = location(id);
        return Map.of("id", loc.get("id"), "code", loc.get("code"),
                "warehouseId", loc.get("warehouse_id"),
                "capacityUnits", loc.get("capacity_units"), "active", loc.get("active"));
    }

    @PostMapping("/locations")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createLocation(@RequestBody LocationRequest req) {
        require(req.code(), req.name());
        if (req.capacityUnits() == null || req.capacityUnits() <= 0) {
            throw new IllegalArgumentException("capacityUnits must be positive");
        }
        warehouse(req.warehouseId());
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement("""
                    INSERT INTO storage_locations (warehouse_id, code, name, capacity_units)
                    VALUES (?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, req.warehouseId());
            ps.setString(2, req.code().trim());
            ps.setString(3, req.name().trim());
            ps.setInt(4, req.capacityUnits());
            return ps;
        }, kh);
        log.info("Created location {} with capacity {}", req.code(), req.capacityUnits());
        return location(kh.getKey().longValue());
    }

    private static void require(String a, String b) {
        if (a == null || a.isBlank() || b == null || b.isBlank()) {
            throw new IllegalArgumentException("code and name are required");
        }
    }
}

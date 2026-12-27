package edu.devops.warehouse.supplierservice;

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
@RequestMapping("/api/suppliers")
public class SupplierController {
    private static final Logger log = LoggerFactory.getLogger(SupplierController.class);
    private final JdbcTemplate jdbc;
    public SupplierController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record SupplierRequest(String code, String name, String contactName,
                                  String email, String phone, Boolean active) {}

    @GetMapping
    public List<Map<String, Object>> list() {
        return jdbc.queryForList("SELECT * FROM suppliers ORDER BY id");
    }

    @GetMapping("/{id}")
    public Map<String, Object> get(@PathVariable long id) {
        return jdbc.queryForList("SELECT * FROM suppliers WHERE id = ?", id).stream().findFirst()
                .orElseThrow(() -> new NoSuchElementException("Supplier not found: " + id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> create(@RequestBody SupplierRequest req) {
        if (req.code() == null || req.code().isBlank() || req.name() == null || req.name().isBlank()) {
            throw new IllegalArgumentException("code and name are required");
        }
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement("""
                    INSERT INTO suppliers (code, name, contact_name, email, phone, active)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, req.code().trim());
            ps.setString(2, req.name().trim());
            ps.setString(3, req.contactName());
            ps.setString(4, req.email());
            ps.setString(5, req.phone());
            ps.setBoolean(6, req.active() == null || req.active());
            return ps;
        }, kh);
        log.info("Created supplier {}", req.code());
        return get(kh.getKey().longValue());
    }
}

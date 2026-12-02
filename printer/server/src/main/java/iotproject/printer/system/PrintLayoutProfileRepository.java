package iotproject.printer.system;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import iotproject.printer.render.LegacyEscPosRenderer;
import iotproject.printer.render.NativeEscPosRenderer;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Repository
public class PrintLayoutProfileRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public PrintLayoutProfileRepository(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    public List<Profile> findAll() {
        return jdbc.query("""
                SELECT id, name, format, layout::text AS layout, native_settings::text AS native_settings,
                       include_print_time, is_default, updated_by, updated_at
                FROM printer_layout_profiles ORDER BY is_default DESC, lower(name), id
                """, (rs, row) -> new Profile(rs.getObject("id", UUID.class), rs.getString("name"),
                rs.getString("format"), readJson(rs.getString("layout"), LegacyEscPosRenderer.LayoutSettings.class),
                readJson(rs.getString("native_settings"), NativeEscPosRenderer.Settings.class),
                rs.getBoolean("include_print_time"), rs.getBoolean("is_default"), rs.getString("updated_by"),
                rs.getTimestamp("updated_at").toInstant().toString()));
    }

    public ActiveLayout activeLayout() {
        return jdbc.query("""
                SELECT layout::text AS layout, include_print_time FROM printer_layout_profiles
                WHERE is_default = TRUE LIMIT 1
                """, rs -> rs.next()
                ? new ActiveLayout(readJson(rs.getString("layout"), LegacyEscPosRenderer.LayoutSettings.class),
                    rs.getBoolean("include_print_time"))
                : new ActiveLayout(LegacyEscPosRenderer.LayoutSettings.defaults(), true));
    }

    @Transactional
    public void save(ProfileInput input, String operator) throws JsonProcessingException {
        if (input.makeDefault()) jdbc.update("UPDATE printer_layout_profiles SET is_default = FALSE WHERE is_default = TRUE");
        jdbc.update("DELETE FROM printer_layout_profiles WHERE lower(name) = lower(?) AND id <> ?", input.name().trim(), input.id());
        jdbc.update("""
                INSERT INTO printer_layout_profiles (id, name, format, layout, native_settings,
                    include_print_time, is_default, updated_by)
                VALUES (?, ?, ?, ?::jsonb, ?::jsonb, ?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET name = EXCLUDED.name, format = EXCLUDED.format,
                    layout = EXCLUDED.layout, native_settings = EXCLUDED.native_settings,
                    include_print_time = EXCLUDED.include_print_time,
                    is_default = EXCLUDED.is_default, updated_by = EXCLUDED.updated_by,
                    updated_at = CURRENT_TIMESTAMP
                """, input.id(), input.name().trim(), input.makeDefault() ? "image" : input.format(), mapper.writeValueAsString(input.layout().validated()),
                mapper.writeValueAsString(input.nativeSettings().validated()), input.includePrintTime(), input.makeDefault(), operator);
    }

    @Transactional
    public boolean makeDefault(UUID id) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM printer_layout_profiles WHERE id = ?", Integer.class, id);
        if (count == null || count == 0) return false;
        jdbc.update("UPDATE printer_layout_profiles SET is_default = FALSE, updated_at = CURRENT_TIMESTAMP WHERE is_default = TRUE");
        jdbc.update("UPDATE printer_layout_profiles SET is_default = TRUE, format = 'image', updated_at = CURRENT_TIMESTAMP WHERE id = ?", id);
        return true;
    }

    @Transactional
    public boolean delete(UUID id) {
        Boolean wasDefault = jdbc.query("SELECT is_default FROM printer_layout_profiles WHERE id = ?",
                rs -> rs.next() ? rs.getBoolean(1) : null, id);
        if (wasDefault == null) return false;
        jdbc.update("DELETE FROM printer_layout_profiles WHERE id = ?", id);
        if (wasDefault) jdbc.update("UPDATE printer_layout_profiles SET is_default = TRUE, updated_at = CURRENT_TIMESTAMP WHERE id = (SELECT id FROM printer_layout_profiles ORDER BY lower(name), id LIMIT 1)");
        return true;
    }

    private <T> T readJson(String json, Class<T> type) {
        try { return mapper.readValue(json, type); }
        catch (JsonProcessingException error) { throw new IllegalStateException("Stored print layout is invalid", error); }
    }

    public record ActiveLayout(LegacyEscPosRenderer.LayoutSettings settings, boolean includePrintTime) {}
    public record Profile(UUID id, String name, String format, LegacyEscPosRenderer.LayoutSettings layout,
                         NativeEscPosRenderer.Settings nativeSettings, boolean includePrintTime,
                         boolean isDefault, String updatedBy, String updatedAt) {}
    public record ProfileInput(UUID id, String name, String format, LegacyEscPosRenderer.LayoutSettings layout,
                               NativeEscPosRenderer.Settings nativeSettings, boolean includePrintTime,
                               boolean makeDefault, String deviceId, String operator) {}
}

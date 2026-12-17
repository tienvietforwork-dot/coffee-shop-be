package com.coffeeshop.stats.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Stores focused before/after snapshots for merchandising changes. */
@Service
@RequiredArgsConstructor
public class MerchandisingChangeHistoryService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public void record(String entityType, Long entityId, String action,
                       Object beforeState, Object afterState, String note) {
        jdbc.update("""
                INSERT INTO merchandising_change_history
                    (entity_type, entity_id, action, actor, before_state, after_state, note, changed_at)
                VALUES (?, ?, ?, ?, ?::jsonb, ?::jsonb, ?, now())
                """, entityType, entityId, action, actor(), json(beforeState), json(afterState), note);
    }

    public List<Map<String, Object>> history(String entityType, Long entityId) {
        return jdbc.query("""
                SELECT id, entity_type, entity_id, action, actor, before_state::text AS before_state,
                       after_state::text AS after_state, note, changed_at
                FROM merchandising_change_history
                WHERE entity_type = ? AND entity_id = ?
                ORDER BY changed_at DESC, id DESC
                LIMIT 200
                """, (rs, row) -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", rs.getLong("id"));
            item.put("entityType", rs.getString("entity_type"));
            item.put("entityId", rs.getLong("entity_id"));
            item.put("action", rs.getString("action"));
            item.put("actor", rs.getString("actor"));
            item.put("beforeState", tree(rs.getString("before_state")));
            item.put("afterState", tree(rs.getString("after_state")));
            item.put("note", rs.getString("note"));
            item.put("changedAt", rs.getTimestamp("changed_at").toLocalDateTime());
            return item;
        }, entityType, entityId);
    }

    private String actor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication == null || !authentication.isAuthenticated() ? "SYSTEM" : authentication.getName();
    }

    private String json(Object value) {
        if (value == null) return null;
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Unable to serialize merchandising history snapshot", e);
        }
    }

    private Object tree(String value) {
        if (value == null) return null;
        try {
            return objectMapper.readTree(value);
        } catch (JsonProcessingException e) {
            return value;
        }
    }
}

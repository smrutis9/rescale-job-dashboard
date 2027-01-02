package com.rescale.jobs;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Only these fixed expressions may appear in ORDER BY and cursor comparisons. */
public enum JobOrder {
    ID("j.id"), NAME("lower(j.name)"), CREATED("j.created_at"), STATUS("latest.status_type");

    final String column;

    JobOrder(String column) {
        this.column = column;
    }

    record Cursor(long id, Object value) {}

    // Preserve numeric ID cursors for existing REST and MCP clients.
    Object encode(JobView row, boolean ascending) {
        if (this == ID) return row.id();
        String value = switch (this) {
            case NAME -> row.name();
            case CREATED -> row.createdAt().toString();
            case STATUS -> row.status().name();
            default -> throw new IllegalStateException();
        };
        String token = prefix(ascending) + row.id() + ":" + value;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(token.getBytes(StandardCharsets.UTF_8));
    }

    private String prefix(boolean ascending) {
        return name() + (ascending ? ":asc:" : ":desc:");
    }

    Cursor decode(String after, boolean ascending) {
        if (after == null) return null;
        try {
            if (after.length() > 1600) throw new IllegalArgumentException();
            if (this == ID) return new Cursor(positiveId(after), null);
            String token = new String(Base64.getUrlDecoder().decode(after), StandardCharsets.UTF_8);
            String prefix = prefix(ascending);
            if (!token.startsWith(prefix)) throw new IllegalArgumentException();
            String[] parts = token.substring(prefix.length()).split(":", 2);
            if (parts.length != 2 || parts[1].isBlank() || parts[1].length() > 255 || parts[1].contains("\0")) {
                throw new IllegalArgumentException();
            }
            Object value = switch (this) {
                case NAME -> parts[1];
                case CREATED -> Instant.parse(parts[1]).atOffset(ZoneOffset.UTC);
                case STATUS -> StatusType.valueOf(parts[1]).name();
                default -> throw new IllegalStateException();
            };
            return new Cursor(positiveId(parts[0]), value);
        } catch (IllegalArgumentException | java.time.DateTimeException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid cursor for selected order");
        }
    }

    private static long positiveId(String value) {
        long id = Long.parseLong(value);
        if (id < 1) throw new IllegalArgumentException();
        return id;
    }
}

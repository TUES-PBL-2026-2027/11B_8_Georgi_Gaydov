package com.setforge.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;

public class JsonHttpHelper {
    private static final int MAX_BODY_BYTES = 1_048_576;
    private static final String CONTENT_TYPE_JSON = "application/json; charset=utf-8";

    private final ObjectMapper objectMapper;

    public JsonHttpHelper() {
        this.objectMapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    public <T> T readJson(HttpExchange exchange, Class<T> targetType) throws IOException {
        Objects.requireNonNull(targetType, "targetType is required.");
        byte[] bytes;
        try (InputStream in = exchange.getRequestBody()) {
            bytes = in.readNBytes(MAX_BODY_BYTES + 1);
        }
        if (bytes.length > MAX_BODY_BYTES) {
            throw new IllegalArgumentException("Request body exceeds 1 MB limit.");
        }
        if (bytes.length == 0 || new String(bytes, StandardCharsets.UTF_8).isBlank()) {
            throw new IllegalArgumentException("Request body is required.");
        }
        try {
            return objectMapper.readValue(bytes, targetType);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid JSON request: " + e.getOriginalMessage());
        }
    }

    public void sendJson(HttpExchange exchange, int statusCode, Object payload) throws IOException {
        byte[] body = objectMapper.writeValueAsBytes(payload);
        exchange.getResponseHeaders().set("Content-Type", CONTENT_TYPE_JSON);
        exchange.sendResponseHeaders(statusCode, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    public void sendNoContent(HttpExchange exchange) throws IOException {
        // -1 tells JDK HttpServer there is no response body (0 would start chunked encoding).
        exchange.sendResponseHeaders(204, -1);
        exchange.close();
    }

    public void sendError(HttpExchange exchange, int statusCode, String message) throws IOException {
        sendJson(exchange, statusCode, Map.of("error", message));
    }

    public String normalizePath(HttpExchange exchange) {
        String raw = exchange.getRequestURI().getPath();
        if (raw.length() > 1 && raw.endsWith("/")) {
            return raw.substring(0, raw.length() - 1);
        }
        return raw;
    }

    public int parsePositiveId(String raw) {
        try {
            int id = Integer.parseInt(raw);
            if (id <= 0) {
                throw new IllegalArgumentException("ID must be a positive integer: " + raw);
            }
            return id;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid numeric ID: " + raw);
        }
    }

    public <T> T requireField(T value, String fieldName) {
        if (value == null) {
            throw new IllegalArgumentException(fieldName + " is required.");
        }
        return value;
    }
}
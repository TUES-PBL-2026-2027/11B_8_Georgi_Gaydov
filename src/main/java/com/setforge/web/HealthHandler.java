package com.setforge.web;

import com.setforge.data.postgres.ConnectionProvider;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.util.Map;
import java.util.Objects;

public class HealthHandler extends BaseApiHandler {
    private final ConnectionProvider connectionProvider;

    public HealthHandler(JsonHttpHelper http, ConnectionProvider connectionProvider) {
        super(http);
        this.connectionProvider = Objects.requireNonNull(connectionProvider, "connectionProvider is required.");
    }

    @Override
    protected void handleRequest(HttpExchange exchange) throws IOException {
        if (!http.normalizePath(exchange).equals("/api/health")) {
            http.sendError(exchange, 404, "Endpoint not found.");
            return;
        }
        if (!exchange.getRequestMethod().equals("GET")) {
            http.sendError(exchange, 405, "Method not allowed.");
            return;
        }
        boolean dbUp = connectionProvider.ping();
        if (dbUp) {
            http.sendJson(exchange, 200, Map.of("status", "ok", "database", "up"));
        } else {
            http.sendJson(exchange, 503, Map.of("status", "degraded", "database", "down"));
        }
    }
}
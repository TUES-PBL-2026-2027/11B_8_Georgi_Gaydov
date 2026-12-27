package com.setforge.web;

import com.setforge.service.AnalyticsService;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.util.Objects;

public class AnalyticsHandler extends BaseApiHandler {
    private final AnalyticsService analyticsService;

    public AnalyticsHandler(JsonHttpHelper http, AnalyticsService analyticsService) {
        super(http);
        this.analyticsService = Objects.requireNonNull(analyticsService, "analyticsService is required.");
    }

    @Override
    protected void handleRequest(HttpExchange exchange) throws IOException {
        String path = http.normalizePath(exchange);
        if (!path.equals("/api/analytics/prs") && !path.equals("/api/analytics/volume")) {
            http.sendError(exchange, 404, "Endpoint not found.");
            return;
        }
        if (!exchange.getRequestMethod().equals("GET")) {
            http.sendError(exchange, 405, "Method not allowed.");
            return;
        }
        if (path.equals("/api/analytics/prs")) {
            http.sendJson(exchange, 200, analyticsService.getExercisePrLeaderboard());
        } else {
            http.sendJson(exchange, 200, analyticsService.getWeeklyMuscleVolume());
        }
    }
}
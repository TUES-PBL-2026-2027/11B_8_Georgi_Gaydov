package com.setforge.web;

import com.setforge.domain.model.Equipment;
import com.setforge.domain.model.Exercise;
import com.setforge.domain.model.MuscleGroup;
import com.setforge.service.ExerciseService;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ExerciseHandler extends BaseApiHandler {
    private static final Pattern BY_ID = Pattern.compile("^/api/exercises/([^/]+)$");

    private final ExerciseService exerciseService;

    public ExerciseHandler(JsonHttpHelper http, ExerciseService exerciseService) {
        super(http);
        this.exerciseService = Objects.requireNonNull(exerciseService, "exerciseService is required.");
    }

    @Override
    protected void handleRequest(HttpExchange exchange) throws IOException {
        String path = http.normalizePath(exchange);
        String method = exchange.getRequestMethod();

        if (path.equals("/api/exercises")) {
            if (method.equals("GET")) {
                http.sendJson(exchange, 200, exerciseService.listExercises());
                return;
            }
            if (method.equals("POST")) {
                ExerciseRequest req = http.readJson(exchange, ExerciseRequest.class);
                Exercise created = exerciseService.createExercise(
                        http.requireField(req.name(), "name"),
                        http.requireField(req.muscleGroup(), "muscleGroup"),
                        http.requireField(req.equipment(), "equipment"));
                http.sendJson(exchange, 201, created);
                return;
            }
            http.sendError(exchange, 405, "Method not allowed.");
            return;
        }

        Matcher matcher = BY_ID.matcher(path);
        if (matcher.matches()) {
            int id = http.parsePositiveId(matcher.group(1));
            if (method.equals("GET")) {
                http.sendJson(exchange, 200, exerciseService.getExercise(id));
                return;
            }
            if (method.equals("PUT")) {
                ExerciseRequest req = http.readJson(exchange, ExerciseRequest.class);
                Exercise updated = exerciseService.updateExercise(
                        id,
                        http.requireField(req.name(), "name"),
                        http.requireField(req.muscleGroup(), "muscleGroup"),
                        http.requireField(req.equipment(), "equipment"));
                http.sendJson(exchange, 200, updated);
                return;
            }
            if (method.equals("DELETE")) {
                exerciseService.deleteExercise(id);
                http.sendNoContent(exchange);
                return;
            }
            http.sendError(exchange, 405, "Method not allowed.");
            return;
        }

        http.sendError(exchange, 404, "Endpoint not found.");
    }

    private record ExerciseRequest(String name, MuscleGroup muscleGroup, Equipment equipment) {
    }
}
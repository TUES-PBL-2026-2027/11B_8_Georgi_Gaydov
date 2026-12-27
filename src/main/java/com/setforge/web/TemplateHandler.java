package com.setforge.web;

import com.setforge.domain.model.ProgressionType;
import com.setforge.domain.model.WorkoutTemplate;
import com.setforge.service.TemplateService;
import com.setforge.service.TemplateService.TemplateItemInput;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class TemplateHandler extends BaseApiHandler {
    private static final Pattern BY_ID = Pattern.compile("^/api/templates/([^/]+)$");

    private final TemplateService templateService;

    public TemplateHandler(JsonHttpHelper http, TemplateService templateService) {
        super(http);
        this.templateService = Objects.requireNonNull(templateService, "templateService is required.");
    }

    @Override
    protected void handleRequest(HttpExchange exchange) throws IOException {
        String path = http.normalizePath(exchange);
        String method = exchange.getRequestMethod();

        if (path.equals("/api/templates")) {
            if (method.equals("GET")) {
                http.sendJson(exchange, 200, templateService.listTemplates());
                return;
            }
            if (method.equals("POST")) {
                TemplateRequest req = http.readJson(exchange, TemplateRequest.class);
                WorkoutTemplate created = templateService.createTemplate(
                        http.requireField(req.name(), "name"),
                        http.requireField(req.progressionType(), "progressionType"),
                        mapItems(req.exercises()));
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
                http.sendJson(exchange, 200, templateService.getTemplate(id));
                return;
            }
            if (method.equals("PUT")) {
                TemplateRequest req = http.readJson(exchange, TemplateRequest.class);
                WorkoutTemplate updated = templateService.updateTemplate(
                        id,
                        http.requireField(req.name(), "name"),
                        http.requireField(req.progressionType(), "progressionType"),
                        mapItems(req.exercises()));
                http.sendJson(exchange, 200, updated);
                return;
            }
            if (method.equals("DELETE")) {
                templateService.deleteTemplate(id);
                http.sendNoContent(exchange);
                return;
            }
            http.sendError(exchange, 405, "Method not allowed.");
            return;
        }

        http.sendError(exchange, 404, "Endpoint not found.");
    }

    private List<TemplateItemInput> mapItems(List<TemplateItemRequest> items) {
        http.requireField(items, "exercises");
        return items.stream()
                .map(item -> {
                    http.requireField(item, "exercise item");
                    return new TemplateItemInput(
                            http.requireField(item.sortOrder(), "sortOrder"),
                            http.requireField(item.exerciseId(), "exerciseId"),
                            http.requireField(item.targetSets(), "targetSets"),
                            http.requireField(item.minReps(), "minReps"),
                            http.requireField(item.maxReps(), "maxReps"),
                            http.requireField(item.workingWeightKg(), "workingWeightKg"));
                })
                .toList();
    }

    private record TemplateRequest(String name, ProgressionType progressionType, List<TemplateItemRequest> exercises) {
    }

    private record TemplateItemRequest(
            Integer sortOrder,
            Integer exerciseId,
            Integer targetSets,
            Integer minReps,
            Integer maxReps,
            BigDecimal workingWeightKg) {
    }
}
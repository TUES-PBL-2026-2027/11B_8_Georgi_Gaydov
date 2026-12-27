package com.setforge.web;

import com.setforge.domain.model.SetLog;
import com.setforge.domain.model.WorkoutSession;
import com.setforge.service.WorkoutSessionService;
import com.setforge.service.WorkoutSessionService.SessionCompletionResult;
import com.setforge.service.WorkoutSessionService.SessionDetails;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SessionHandler extends BaseApiHandler {
    private static final Pattern BY_ID = Pattern.compile("^/api/sessions/([^/]+)$");
    private static final Pattern START = Pattern.compile("^/api/sessions/([^/]+)/start$");
    private static final Pattern CANCEL = Pattern.compile("^/api/sessions/([^/]+)/cancel$");
    private static final Pattern COMPLETE = Pattern.compile("^/api/sessions/([^/]+)/complete$");
    private static final Pattern SETS = Pattern.compile("^/api/sessions/([^/]+)/sets$");
    private static final Pattern SET_BY_ID = Pattern.compile("^/api/sessions/([^/]+)/sets/([^/]+)$");

    private final WorkoutSessionService sessionService;

    public SessionHandler(JsonHttpHelper http, WorkoutSessionService sessionService) {
        super(http);
        this.sessionService = Objects.requireNonNull(sessionService, "sessionService is required.");
    }

    @Override
    protected void handleRequest(HttpExchange exchange) throws IOException {
        String path = http.normalizePath(exchange);
        String method = exchange.getRequestMethod();

        if (path.equals("/api/sessions")) {
            if (method.equals("GET")) {
                http.sendJson(exchange, 200, sessionService.listSessions());
                return;
            }
            if (method.equals("POST")) {
                CreateSessionRequest req = http.readJson(exchange, CreateSessionRequest.class);
                WorkoutSession created = sessionService.createSession(
                        req.templateId(),
                        http.requireField(req.sessionName(), "sessionName"));
                http.sendJson(exchange, 201, created);
                return;
            }
            http.sendError(exchange, 405, "Method not allowed.");
            return;
        }

        Matcher byId = BY_ID.matcher(path);
        if (byId.matches()) {
            if (!method.equals("GET")) {
                http.sendError(exchange, 405, "Method not allowed.");
                return;
            }
            SessionDetails details = sessionService.getSessionDetails(http.parsePositiveId(byId.group(1)));
            http.sendJson(exchange, 200, details);
            return;
        }

        Matcher start = START.matcher(path);
        if (start.matches()) {
            if (!method.equals("POST")) {
                http.sendError(exchange, 405, "Method not allowed.");
                return;
            }
            http.sendJson(exchange, 200, sessionService.startSession(http.parsePositiveId(start.group(1))));
            return;
        }

        Matcher cancel = CANCEL.matcher(path);
        if (cancel.matches()) {
            if (!method.equals("POST")) {
                http.sendError(exchange, 405, "Method not allowed.");
                return;
            }
            http.sendJson(exchange, 200, sessionService.cancelSession(http.parsePositiveId(cancel.group(1))));
            return;
        }

        Matcher complete = COMPLETE.matcher(path);
        if (complete.matches()) {
            if (!method.equals("POST")) {
                http.sendError(exchange, 405, "Method not allowed.");
                return;
            }
            SessionCompletionResult result = sessionService.completeSession(http.parsePositiveId(complete.group(1)));
            http.sendJson(exchange, 200, result);
            return;
        }

        Matcher sets = SETS.matcher(path);
        if (sets.matches()) {
            if (!method.equals("POST")) {
                http.sendError(exchange, 405, "Method not allowed.");
                return;
            }
            int sessionId = http.parsePositiveId(sets.group(1));
            LogSetRequest req = http.readJson(exchange, LogSetRequest.class);
            SetLog logged = sessionService.logSet(
                    sessionId,
                    http.requireField(req.exerciseId(), "exerciseId"),
                    http.requireField(req.weightKg(), "weightKg"),
                    http.requireField(req.reps(), "reps"),
                    http.requireField(req.rpe(), "rpe"));
            http.sendJson(exchange, 201, logged);
            return;
        }

        Matcher setById = SET_BY_ID.matcher(path);
        if (setById.matches()) {
            if (!method.equals("DELETE")) {
                http.sendError(exchange, 405, "Method not allowed.");
                return;
            }
            int sessionId = http.parsePositiveId(setById.group(1));
            int setId = http.parsePositiveId(setById.group(2));
            sessionService.deleteSet(sessionId, setId);
            http.sendNoContent(exchange);
            return;
        }

        http.sendError(exchange, 404, "Endpoint not found.");
    }

    private record CreateSessionRequest(Integer templateId, String sessionName) {
    }

    private record LogSetRequest(Integer exerciseId, BigDecimal weightKg, Integer reps, BigDecimal rpe) {
    }
}
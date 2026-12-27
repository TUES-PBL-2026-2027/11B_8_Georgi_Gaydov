package com.setforge;

import com.setforge.data.postgres.ConnectionProvider;
import com.setforge.data.postgres.JdbcTransactionRunner;
import com.setforge.data.postgres.PostgresAnalyticsRepository;
import com.setforge.data.postgres.PostgresExerciseRepository;
import com.setforge.data.postgres.PostgresMilestoneRepository;
import com.setforge.data.postgres.PostgresSessionRepository;
import com.setforge.data.postgres.PostgresTemplateRepository;
import com.setforge.domain.model.ProgressionType;
import com.setforge.domain.observer.SessionCompletedObserver;
import com.setforge.domain.progression.DoubleProgressionStrategy;
import com.setforge.domain.progression.LinearProgressionStrategy;
import com.setforge.domain.progression.ProgressionStrategy;
import com.setforge.domain.progression.RpeDeloadStrategy;
import com.setforge.service.AnalyticsService;
import com.setforge.service.ExerciseService;
import com.setforge.service.TemplateService;
import com.setforge.service.TransactionRunner;
import com.setforge.service.WorkoutSessionService;
import com.setforge.service.observer.MilestoneDetectionObserver;
import com.setforge.service.observer.ProgressionTargetObserver;
import com.setforge.web.AnalyticsHandler;
import com.setforge.web.ExerciseHandler;
import com.setforge.web.HealthHandler;
import com.setforge.web.JsonHttpHelper;
import com.setforge.web.SessionHandler;
import com.setforge.web.TemplateHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

public class AppMain {
    private static final Logger LOGGER = System.getLogger(AppMain.class.getName());
    private static final int DEFAULT_PORT = 8080;
    private static final int SHUTDOWN_DELAY_SECONDS = 1;

    public static void main(String[] args) throws IOException {
        int port = parsePort(System.getenv("PORT"));
        String dbUrl = requireEnv("DB_URL");
        String dbUser = requireEnv("DB_USER");
        String dbPassword = requireEnv("DB_PASSWORD");

        // Composition root: wire every layer once via constructor injection.
        ConnectionProvider connectionProvider = new ConnectionProvider(dbUrl, dbUser, dbPassword);
        TransactionRunner txRunner = new JdbcTransactionRunner(connectionProvider);

        PostgresExerciseRepository exerciseRepo = new PostgresExerciseRepository(connectionProvider);
        PostgresTemplateRepository templateRepo = new PostgresTemplateRepository(connectionProvider);
        PostgresSessionRepository sessionRepo = new PostgresSessionRepository(connectionProvider);
        PostgresMilestoneRepository milestoneRepo = new PostgresMilestoneRepository(connectionProvider);
        PostgresAnalyticsRepository analyticsRepo = new PostgresAnalyticsRepository(connectionProvider);

        Map<ProgressionType, ProgressionStrategy> strategies = Map.of(
                ProgressionType.LINEAR, new LinearProgressionStrategy(),
                ProgressionType.DOUBLE_PROGRESSION, new DoubleProgressionStrategy(),
                ProgressionType.RPE_DELOAD, new RpeDeloadStrategy());

        List<SessionCompletedObserver> observers = List.of(
                new ProgressionTargetObserver(templateRepo, milestoneRepo, strategies),
                new MilestoneDetectionObserver(sessionRepo, milestoneRepo));

        ExerciseService exerciseService = new ExerciseService(exerciseRepo, templateRepo, sessionRepo, milestoneRepo);
        TemplateService templateService = new TemplateService(templateRepo, exerciseRepo);
        WorkoutSessionService sessionService = new WorkoutSessionService(
                sessionRepo, templateRepo, exerciseRepo, milestoneRepo, txRunner, observers);
        AnalyticsService analyticsService = new AnalyticsService(analyticsRepo);

        JsonHttpHelper http = new JsonHttpHelper();
        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/api/health", new HealthHandler(http, connectionProvider));
        server.createContext("/api/exercises", new ExerciseHandler(http, exerciseService));
        server.createContext("/api/templates", new TemplateHandler(http, templateService));
        server.createContext("/api/sessions", new SessionHandler(http, sessionService));
        server.createContext("/api/analytics", new AnalyticsHandler(http, analyticsService));
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            LOGGER.log(Level.INFO, "Shutting down SetForge server...");
            server.stop(SHUTDOWN_DELAY_SECONDS);
        }));

        server.start();
        LOGGER.log(Level.INFO, "SetForge backend listening on port " + port);
    }

    private static String requireEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Required environment variable is missing: " + name);
        }
        return value;
    }

    private static int parsePort(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_PORT;
        }
        int port = Integer.parseInt(raw.trim());
        if (port < 1 || port > 65535) {
            throw new IllegalStateException("PORT must be between 1 and 65535: " + port);
        }
        return port;
    }
}
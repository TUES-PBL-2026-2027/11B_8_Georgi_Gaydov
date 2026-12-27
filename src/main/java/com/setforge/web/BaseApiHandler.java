package com.setforge.web;

import com.setforge.domain.exception.ConflictException;
import com.setforge.domain.exception.InvalidSessionStateException;
import com.setforge.domain.exception.NotFoundException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.Objects;

public abstract class BaseApiHandler implements HttpHandler {
    private static final Logger LOGGER = System.getLogger(BaseApiHandler.class.getName());

    protected final JsonHttpHelper http;

    protected BaseApiHandler(JsonHttpHelper http) {
        this.http = Objects.requireNonNull(http, "http helper is required.");
    }

    @Override
    public final void handle(HttpExchange exchange) {
        try {
            handleRequest(exchange);
        } catch (IllegalArgumentException e) {
            safeSendError(exchange, 400, e.getMessage());
        } catch (NotFoundException e) {
            safeSendError(exchange, 404, e.getMessage());
        } catch (ConflictException | InvalidSessionStateException e) {
            safeSendError(exchange, 409, e.getMessage());
        } catch (Exception e) {
            LOGGER.log(Level.ERROR, "Unhandled error serving " + exchange.getRequestMethod() + " " + exchange.getRequestURI(), e);
            safeSendError(exchange, 500, "Internal server error.");
        }
    }

    protected abstract void handleRequest(HttpExchange exchange) throws IOException;

    private void safeSendError(HttpExchange exchange, int statusCode, String message) {
        try {
            http.sendError(exchange, statusCode, message);
        } catch (IOException ioEx) {
            LOGGER.log(Level.WARNING, "Failed to write HTTP error response.", ioEx);
            exchange.close();
        }
    }
}
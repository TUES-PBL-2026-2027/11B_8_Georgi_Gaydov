package com.setforge.data.postgres;

import com.setforge.domain.exception.ConflictException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Objects;
import java.util.function.Supplier;

public class ConnectionProvider {
    private static final String SQL_STATE_UNIQUE_VIOLATION = "23505";
    private static final String SQL_STATE_FK_VIOLATION = "23503";
    private static final String SQL_STATE_CHECK_VIOLATION = "23514";
    private static final String SQL_STATE_INVALID_SYNTAX = "22P02";

    private final String url;
    private final String user;
    private final String password;
    // Shares a single JDBC Connection across all repositories participating in a transaction.
    private final ThreadLocal<Connection> activeTransaction = new ThreadLocal<>();

    public ConnectionProvider(String url, String user, String password) {
        this.url = requireNonBlank(url, "DB_URL");
        this.user = requireNonBlank(user, "DB_USER");
        this.password = Objects.requireNonNull(password, "DB_PASSWORD is required.");
    }

    public <T> T execute(SqlFunction<Connection, T> action) {
        Connection txConn = activeTransaction.get();
        if (txConn != null) {
            try {
                return action.apply(txConn);
            } catch (SQLException e) {
                throw translateSqlException(e);
            }
        }
        try (Connection conn = DriverManager.getConnection(url, user, password)) {
            return action.apply(conn);
        } catch (SQLException e) {
            throw translateSqlException(e);
        }
    }

    public <T> T runInTransaction(Supplier<T> work) {
        if (activeTransaction.get() != null) {
            return work.get();
        }
        try (Connection conn = DriverManager.getConnection(url, user, password)) {
            conn.setAutoCommit(false);
            activeTransaction.set(conn);
            try {
                T result = work.get();
                conn.commit();
                return result;
            } catch (SQLException sqlEx) {
                rollbackSafely(conn, sqlEx);
                throw translateSqlException(sqlEx);
            } catch (RuntimeException | Error ex) {
                rollbackSafely(conn, ex);
                throw ex;
            } finally {
                activeTransaction.remove();
            }
        } catch (SQLException e) {
            throw translateSqlException(e);
        }
    }

    public boolean ping() {
        try (Connection conn = DriverManager.getConnection(url, user, password);
             PreparedStatement ps = conn.prepareStatement("SELECT 1")) {
            ps.execute();
            return true;
        } catch (SQLException e) {
            return false;
        }
    }

    private static void rollbackSafely(Connection conn, Throwable primaryError) {
        try {
            conn.rollback();
        } catch (SQLException rollbackError) {
            primaryError.addSuppressed(rollbackError);
        }
    }

    private static RuntimeException translateSqlException(SQLException e) {
        String state = e.getSQLState();
        if (SQL_STATE_UNIQUE_VIOLATION.equals(state)) {
            return new ConflictException("A record with the same unique value already exists.");
        }
        if (SQL_STATE_FK_VIOLATION.equals(state)) {
            return new ConflictException("Operation is blocked because the record is still referenced.");
        }
        if (SQL_STATE_CHECK_VIOLATION.equals(state) || SQL_STATE_INVALID_SYNTAX.equals(state)) {
            return new IllegalArgumentException("Input failed database validation constraints.");
        }
        return new RuntimeException("Database operation failed.", e);
    }

    private static String requireNonBlank(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " is required.");
        }
        return value;
    }

    @FunctionalInterface
    public interface SqlFunction<T, R> {
        R apply(T value) throws SQLException;
    }
}
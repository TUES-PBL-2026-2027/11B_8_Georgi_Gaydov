package com.setforge.data.postgres;

import com.setforge.service.TransactionRunner;
import java.util.Objects;
import java.util.function.Supplier;

public class JdbcTransactionRunner implements TransactionRunner {
    private final ConnectionProvider connectionProvider;

    public JdbcTransactionRunner(ConnectionProvider connectionProvider) {
        this.connectionProvider = Objects.requireNonNull(connectionProvider, "connectionProvider is required.");
    }

    @Override
    public <T> T runInTransaction(Supplier<T> work) {
        return connectionProvider.runInTransaction(work);
    }
}
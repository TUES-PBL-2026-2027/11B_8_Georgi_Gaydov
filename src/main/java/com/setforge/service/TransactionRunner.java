package com.setforge.service;

import java.util.function.Supplier;

@FunctionalInterface
public interface TransactionRunner {
    <T> T runInTransaction(Supplier<T> work);
}
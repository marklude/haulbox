package com.haulbox.common.concurrency;

import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Java 21 Virtual Thread executor helpers for high-concurrency non-blocking fan-out.
 */
public final class VirtualThreadExecutors {

    private VirtualThreadExecutors() {
    }

    public static ExecutorService newNamedVirtualExecutor(String prefix) {
        return Executors.newThreadPerTaskExecutor(
                Thread.ofVirtual().name(prefix + "-", 0).factory()
        );
    }

    public static <T> CompletableFuture<T> supplyAsync(ExecutorService executor, Callable<T> task) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return task.call();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }, executor);
    }
}

/*
 * Copyright (c) 2026 Rik Doclo. All rights reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.wowool.sdk;

import com.wowool.sdk.model.WowoolDocument;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Thread-safe object pool for {@link WowoolPipeline} instances. Enables
 * concurrent multi-threaded text analysis in backend servers (e.g., Spring
 * Boot, Quarkus, Obscuro).
 */
public final class WowoolPipelinePool implements AutoCloseable {

    private final int capacity;
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition returned = lock.newCondition();
    private final ArrayDeque<WowoolPipeline> available;
    private final Set<WowoolPipeline> borrowed = Collections.newSetFromMap(new IdentityHashMap<>());
    private volatile boolean closed;
    private final ExecutorService virtualThreadExecutor = Executors.newVirtualThreadPerTaskExecutor();

    /**
     * Initializes a pool of pre-warmed {@link WowoolPipeline} instances.
     *
     * @param engine
     *            The parent {@link WowoolEngine}
     * @param language
     *            Language name (e.g. "dutch", "english")
     * @param capacity
     *            Number of concurrent pipelines to maintain
     * @param domains
     *            List of domains to cascade
     */
    public WowoolPipelinePool(WowoolEngine engine, String language, int capacity, List<String> domains) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Pool capacity must be at least 1, got: " + capacity);
        }
        Objects.requireNonNull(engine, "engine must not be null");
        Objects.requireNonNull(language, "language must not be null");
        List<String> domainList = (domains == null) ? Collections.emptyList() : List.copyOf(domains);
        this.capacity = capacity;
        this.available = new ArrayDeque<>(capacity);

        try {
            for (int i = 0; i < capacity; i++) {
                WowoolPipeline pipeline = engine.createPipeline(language, domainList);
                available.offer(pipeline);
            }
        } catch (Throwable t) {
            close();
            throw (t instanceof RuntimeException re)
                    ? re
                    : new WowoolException("Failed to initialize pipeline pool", t);
        }
    }

    /**
     * Acquires an available pipeline from the pool, blocking indefinitely until one
     * is available.
     *
     * @return An active {@link WowoolPipeline}
     */
    public WowoolPipeline acquire() {
        return acquire(Duration.ofMillis(Long.MAX_VALUE));
    }

    /**
     * Acquires an available pipeline from the pool, waiting up to the specified
     * duration.
     *
     * @param timeout
     *            Maximum wait time
     * @return An active {@link WowoolPipeline}
     * @throws WowoolException
     *             if the wait times out or is interrupted
     * @throws IllegalStateException
     *             if the pool closes before acquisition
     */
    public WowoolPipeline acquire(Duration timeout) {
        long remaining = TimeUnit.NANOSECONDS.convert(timeout);
        lock.lock();
        try {
            ensureOpen();
            while (available.isEmpty()) {
                if (remaining <= 0) {
                    throw new WowoolException(
                            "Timeout waiting for available pipeline in pool (capacity: " + capacity + ")");
                }
                remaining = returned.awaitNanos(remaining);
                ensureOpen();
            }
            WowoolPipeline pipeline = available.removeFirst();
            borrowed.add(pipeline);
            return pipeline;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new WowoolException("Thread interrupted while waiting for pipeline from pool", e);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Returns a borrowed pipeline exactly once. Discard the reference after return.
     * A pipeline returned after shutdown is closed by the pool.
     *
     * @param pipeline
     *            Pipeline to return, or null for a no-op
     * @throws IllegalArgumentException
     *             if this pool has no active loan for the instance
     */
    public void release(WowoolPipeline pipeline) {
        if (pipeline == null) {
            return;
        }
        lock.lock();
        try {
            if (!borrowed.remove(pipeline)) {
                throw new IllegalArgumentException("Pipeline is not currently borrowed from this pool.");
            }
            if (!closed) {
                available.addLast(pipeline);
                returned.signal();
                return;
            }
        } finally {
            lock.unlock();
        }
        pipeline.close();
    }

    /**
     * Executes an action with a leased pipeline, automatically releasing it back to
     * the pool when finished.
     *
     * @param action
     *            The function to execute
     * @param <T>
     *            The return type
     * @return Result of the action
     */
    public <T> T withPipeline(Function<WowoolPipeline, T> action) {
        WowoolPipeline pipeline = acquire();
        try {
            return action.apply(pipeline);
        } finally {
            release(pipeline);
        }
    }

    /**
     * Convenience method to analyze text concurrently using a borrowed pipeline
     * from the pool.
     *
     * @param text
     *            Text to analyze
     * @return Analyzed {@link WowoolDocument}
     */
    public WowoolDocument analyze(String text) {
        return withPipeline(pipeline -> pipeline.analyze(text));
    }

    /**
     * Concurrently analyzes a batch of documents using Project Loom Virtual
     * Threads. Pipelines from this pool are multiplexed across virtual threads
     * without pinning OS carrier threads. Results preserve the exact encounter
     * order of the input collection.
     *
     * @param texts
     *            Collection of texts to analyze
     * @return Ordered list of analyzed {@link WowoolDocument}s
     */
    public List<WowoolDocument> analyzeBatch(Collection<String> texts) {
        Objects.requireNonNull(texts, "texts must not be null");
        ensureOpen();
        if (texts.isEmpty()) {
            return Collections.emptyList();
        }

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<CompletableFuture<WowoolDocument>> futures = texts.stream()
                    .map(text -> CompletableFuture.supplyAsync(() -> analyze(text), executor)).toList();
            List<WowoolDocument> results = new ArrayList<>(futures.size());
            for (CompletableFuture<WowoolDocument> future : futures) {
                try {
                    results.add(future.join());
                } catch (CompletionException ce) {
                    Throwable cause = ce.getCause();
                    if (cause instanceof RuntimeException re) {
                        throw re;
                    }
                    throw new WowoolException("Batch analysis failed: " + cause.getMessage(), cause);
                }
            }
            return Collections.unmodifiableList(results);
        }
    }

    /**
     * Analyzes a stream of texts into a stream of {@link WowoolDocument}s, leasing
     * pipelines from the pool for each element.
     *
     * @param texts
     *            Stream of texts to analyze
     * @return Stream of analyzed documents
     */
    public Stream<WowoolDocument> analyzeStream(Stream<String> texts) {
        Objects.requireNonNull(texts, "texts must not be null");
        ensureOpen();
        return texts.map(this::analyze);
    }

    /**
     * Concurrently analyzes a collection of texts across virtual threads and
     * returns an ordered stream of {@link WowoolDocument}s.
     *
     * @param texts
     *            Collection of texts to analyze
     * @return Stream of analyzed documents in encounter order
     */
    public Stream<WowoolDocument> analyzeStream(Collection<String> texts) {
        return analyzeBatch(texts).stream();
    }

    /**
     * Asynchronously analyzes the specified text on an unpinned Virtual Thread.
     *
     * @param text
     *            Text to analyze
     * @return {@link CompletableFuture} completing with the analyzed
     *         {@link WowoolDocument}
     */
    public CompletableFuture<WowoolDocument> analyzeAsync(String text) {
        return analyzeAsync(text, virtualThreadExecutor);
    }

    /**
     * Asynchronously analyzes the specified text using the provided executor.
     *
     * @param text
     *            Text to analyze
     * @param executor
     *            Executor to schedule the analysis task on
     * @return {@link CompletableFuture} completing with the analyzed
     *         {@link WowoolDocument}
     */
    public CompletableFuture<WowoolDocument> analyzeAsync(String text, Executor executor) {
        Objects.requireNonNull(executor, "executor must not be null");
        ensureOpen();
        return CompletableFuture.supplyAsync(() -> analyze(text), executor);
    }

    /**
     * Returns the total capacity of the pool.
     */
    public int capacity() {
        return capacity;
    }

    /**
     * Returns the number of currently idle pipelines available in the pool.
     */
    public int availableCount() {
        lock.lock();
        try {
            return available.size();
        } finally {
            lock.unlock();
        }
    }

    /**
     * Stops new leases, wakes waiting callers and closes idle pipelines. Active
     * pipelines remain valid until returned. Keep the parent engine open until
     * outstanding work has finished and all pipelines have been released.
     */
    @Override
    public void close() {
        List<WowoolPipeline> idle;
        lock.lock();
        try {
            if (closed) {
                return;
            }
            closed = true;
            returned.signalAll();
            idle = List.copyOf(available);
            available.clear();
        } finally {
            lock.unlock();
        }
        virtualThreadExecutor.shutdown();
        for (WowoolPipeline pipeline : idle) {
            try {
                pipeline.close();
            } catch (RuntimeException ignored) {
                // Continue releasing the remaining native pipelines.
            }
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("WowoolPipelinePool is closed.");
        }
    }
}

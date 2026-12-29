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
import java.util.Arrays;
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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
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

    private static final Duration UNBOUNDED = Duration.ofNanos(Long.MAX_VALUE);

    private final int capacity;
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition returned = lock.newCondition();
    private final ArrayDeque<WowoolPipeline> available;
    private final Set<WowoolPipeline> borrowed = Collections.newSetFromMap(new IdentityHashMap<>());
    private final AtomicLong timeouts = new AtomicLong();
    private int waiting;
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
        this(engine, language, capacity, AnalyzerOptions.defaults(), domains, DomainOptions.defaults());
    }

    /**
     * Initializes a pool of pre-warmed {@link WowoolPipeline} instances with custom
     * {@link AnalyzerOptions} and {@link DomainOptions}.
     *
     * @param engine
     *            The parent {@link WowoolEngine}
     * @param language
     *            Language name (e.g. "dutch", "english")
     * @param capacity
     *            Number of concurrent pipelines to maintain
     * @param analyzerOptions
     *            Analyzer configuration options
     * @param domains
     *            List of domains to cascade
     * @param domainOptions
     *            Domain loading options
     * @since 2.3.0
     */
    public WowoolPipelinePool(WowoolEngine engine, String language, int capacity, AnalyzerOptions analyzerOptions,
            List<String> domains, DomainOptions domainOptions) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Pool capacity must be at least 1, got: " + capacity);
        }
        Objects.requireNonNull(engine, "engine must not be null");
        Objects.requireNonNull(language, "language must not be null");
        Objects.requireNonNull(analyzerOptions, "analyzerOptions must not be null");
        Objects.requireNonNull(domainOptions, "domainOptions must not be null");
        List<String> domainList = (domains == null) ? Collections.emptyList() : List.copyOf(domains);
        this.capacity = capacity;
        this.available = new ArrayDeque<>(capacity);

        try {
            for (int i = 0; i < capacity; i++) {
                WowoolPipeline pipeline = engine.createPipeline(language, analyzerOptions, domainList, domainOptions);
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
        return acquire(UNBOUNDED);
    }

    /**
     * Acquires an available pipeline from the pool, waiting up to the specified
     * duration.
     *
     * @param timeout
     *            Maximum wait time. Zero or negative values request an immediate
     *            attempt.
     * @return An active {@link WowoolPipeline}
     * @throws PipelineTimeoutException
     *             if the wait times out
     * @throws WowoolException
     *             if the thread is interrupted
     * @throws IllegalStateException
     *             if the pool closes before acquisition
     */
    public WowoolPipeline acquire(Duration timeout) {
        ensureOpen();
        long remaining = Math.max(0L, TimeUnit.NANOSECONDS.convert(timeout));
        try {
            long start = System.nanoTime();
            if (!lock.tryLock(remaining, TimeUnit.NANOSECONDS)) {
                ensureOpen();
                throw timeoutFailure();
            }
            try {
                ensureOpen();
                remaining -= System.nanoTime() - start;
                while (available.isEmpty()) {
                    if (remaining <= 0) {
                        throw timeoutFailure();
                    }
                    waiting++;
                    try {
                        remaining = returned.awaitNanos(remaining);
                    } finally {
                        waiting--;
                    }
                    ensureOpen();
                }
                WowoolPipeline pipeline = available.removeFirst();
                borrowed.add(pipeline);
                return pipeline;
            } finally {
                lock.unlock();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new WowoolException("Thread interrupted while waiting for pipeline from pool", e);
        }
    }

    private PipelineTimeoutException timeoutFailure() {
        timeouts.incrementAndGet();
        return new PipelineTimeoutException(capacity);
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
        return withPipeline(UNBOUNDED, action);
    }

    /**
     * Waits for a pipeline and returns it even if the action fails. The timeout
     * limits acquisition only. The callback runs to completion.
     *
     * @param timeout
     *            maximum wait for a pipeline
     * @param action
     *            callback that must not retain or close the pipeline
     * @param <T>
     *            callback result type
     * @return the callback result
     * @throws PipelineTimeoutException
     *             if no pipeline is acquired in time
     * @since 2.2.0
     */
    public <T> T withPipeline(Duration timeout, Function<WowoolPipeline, T> action) {
        Objects.requireNonNull(action, "action must not be null");
        WowoolPipeline pipeline = acquire(timeout);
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
     * Analyzes text with per-document options using a borrowed pipeline from the
     * pool.
     *
     * @param text
     *            Text to analyze
     * @param options
     *            Per-document options
     * @return Analyzed {@link WowoolDocument}
     * @since 2.3.0
     */
    public WowoolDocument analyze(String text, DocumentOptions options) {
        return withPipeline(pipeline -> pipeline.analyze(text, options));
    }

    /**
     * Analyzes text after waiting up to the supplied duration for a pipeline. The
     * timeout does not interrupt native analysis.
     *
     * @param text
     *            input text
     * @param timeout
     *            maximum wait for a pipeline
     * @return analyzed document
     * @throws PipelineTimeoutException
     *             if no pipeline is acquired in time
     * @since 2.2.0
     */
    public WowoolDocument analyze(String text, Duration timeout) {
        return withPipeline(timeout, pipeline -> pipeline.analyze(text));
    }

    /**
     * Analyzes text with per-document options after waiting up to the supplied
     * duration for a pipeline.
     *
     * @param text
     *            input text
     * @param options
     *            per-document options
     * @param timeout
     *            maximum wait for a pipeline
     * @return analyzed document
     * @throws PipelineTimeoutException
     *             if no pipeline is acquired in time
     * @since 2.3.0
     */
    public WowoolDocument analyze(String text, DocumentOptions options, Duration timeout) {
        return withPipeline(timeout, pipeline -> pipeline.analyze(text, options));
    }

    /**
     * Concurrently analyzes a batch with at most {@link #capacity()} virtual
     * workers per call. Input references and results are materialized in memory.
     * The returned list is unmodifiable and preserves encounter order.
     *
     * @param texts
     *            Collection of texts to analyze
     * @return Ordered list of analyzed {@link WowoolDocument}s
     */
    public List<WowoolDocument> analyzeBatch(Collection<String> texts) {
        return analyzeBatch(texts, DocumentOptions.defaults());
    }

    /**
     * Concurrently analyzes a batch of texts applying shared
     * {@link DocumentOptions} across at most {@link #capacity()} virtual workers.
     *
     * @param texts
     *            Collection of texts to analyze
     * @param options
     *            Shared per-document options
     * @return Ordered list of analyzed {@link WowoolDocument}s
     * @since 2.3.0
     */
    public List<WowoolDocument> analyzeBatch(Collection<String> texts, DocumentOptions options) {
        Objects.requireNonNull(texts, "texts must not be null");
        DocumentOptions effectiveOpts = (options == null) ? DocumentOptions.defaults() : options;
        ensureOpen();
        if (texts.isEmpty()) {
            return Collections.emptyList();
        }

        String[] input = texts.toArray(String[]::new);
        WowoolDocument[] results = new WowoolDocument[input.length];
        int workers = Math.min(capacity, input.length);
        AtomicInteger next = new AtomicInteger();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<CompletableFuture<Void>> tasks = new ArrayList<>(workers);
            for (int i = 0; i < workers; i++) {
                tasks.add(CompletableFuture.runAsync(() -> {
                    for (int index = next.getAndIncrement(); index < input.length; index = next.getAndIncrement()) {
                        results[index] = analyze(input[index], effectiveOpts);
                    }
                }, executor));
            }
            try {
                CompletableFuture.allOf(tasks.toArray(CompletableFuture[]::new)).join();
            } catch (CompletionException failure) {
                Throwable cause = failure.getCause();
                if (cause instanceof RuntimeException runtime) {
                    throw runtime;
                }
                throw new WowoolException("Batch analysis failed: " + cause.getMessage(), cause);
            }
            return Collections.unmodifiableList(Arrays.asList(results));
        }
    }

    /**
     * Lazily maps a stream of texts into a stream of {@link WowoolDocument}s,
     * leasing pipelines from the pool for each element.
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
     * Eagerly analyzes the full collection using {@link #analyzeBatch} and returns
     * an ordered stream of {@link WowoolDocument}s.
     *
     * @param texts
     *            Collection of texts to analyze
     * @return Stream of analyzed documents in encounter order
     */
    public Stream<WowoolDocument> analyzeStream(Collection<String> texts) {
        return analyzeBatch(texts).stream();
    }

    /**
     * Asynchronously analyzes the specified text on a virtual thread.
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
     * Point-in-time pool state. A snapshot does not reserve a pipeline.
     *
     * @param capacity
     *            configured number of pipelines
     * @param available
     *            idle pipelines ready for acquisition
     * @param borrowed
     *            outstanding loans
     * @param waiting
     *            callers waiting on the condition for a pipeline
     * @param timeouts
     *            acquisition timeouts since pool creation
     * @param closed
     *            whether shutdown has started
     * @since 2.2.0
     */
    public record Metrics(int capacity, int available, int borrowed, int waiting, long timeouts, boolean closed) {
    }

    /**
     * Reads pool state without exposing individual pipelines or document data.
     *
     * @return a snapshot for monitoring
     * @since 2.2.0
     */
    public Metrics metrics() {
        lock.lock();
        try {
            return new Metrics(capacity, available.size(), borrowed.size(), waiting, timeouts.get(), closed);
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

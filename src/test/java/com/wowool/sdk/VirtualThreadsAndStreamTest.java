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
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VirtualThreadsAndStreamTest {

    private static WowoolEngine engine;

    @BeforeAll
    static void setUp() {
        try {
            engine = WowoolEngine.create();
        } catch (Exception ignored) {
        }
    }

    @AfterAll
    static void tearDown() {
        if (engine != null) {
            engine.close();
        }
    }

    @Test
    void rejectsDuplicateAndForeignReturns() {
        assumeTrue(engine != null, "Requires a licensed native engine");
        try (var pool = engine.pool("dutch", 2); var foreign = engine.pipeline("dutch")) {
            var a = pool.acquire();
            var b = pool.acquire();
            pool.release(a);
            assertThrows(IllegalArgumentException.class, () -> pool.release(a));
            assertThrows(IllegalArgumentException.class, () -> pool.release(foreign));
            assertSame(a, pool.acquire(Duration.ZERO));
            assertThrows(WowoolException.class, () -> pool.acquire(Duration.ZERO));
            pool.release(a);
            pool.release(b);
            assertEquals(2, pool.availableCount());
        }
    }

    @Test
    void shutdownWakesWaitersAndDefersClosingActivePipeline() throws Exception {
        assumeTrue(engine != null, "Requires a licensed native engine");
        try (var pool = engine.pool("dutch", 1)) {
            var active = pool.acquire();
            var waiter = new java.util.concurrent.FutureTask<WowoolPipeline>(() -> pool.acquire());
            Thread.startVirtualThread(waiter);
            awaitWaiters(pool, 1);
            pool.close();
            var failure = assertThrows(ExecutionException.class, () -> waiter.get(2, TimeUnit.SECONDS));
            assertInstanceOf(IllegalStateException.class, failure.getCause());
            assertEquals("Test.", active.analyze("Test.").text());
            pool.release(active);
            assertThrows(IllegalStateException.class, () -> active.analyze("Test."));
            assertEquals(0, pool.availableCount());
            assertEquals(new WowoolPipelinePool.Metrics(1, 0, 0, 0, 0, true), pool.metrics());
        }
    }

    private static void awaitWaiters(WowoolPipelinePool pool, int expected) throws InterruptedException {
        long start = System.nanoTime();
        while (pool.metrics().waiting() < expected && System.nanoTime() - start < 5_000_000_000L) {
            Thread.sleep(1);
        }
        assertEquals(expected, pool.metrics().waiting());
    }

    @Test
    void timedAcquisitionAndCallbackFailurePreserveCapacity() {
        assumeTrue(engine != null, "Requires a licensed native engine");
        try (var pool = engine.pool("dutch", 1)) {
            var held = pool.acquire();
            try {
                assertThrows(PipelineTimeoutException.class, () -> pool.analyze("Busy", Duration.ZERO));
                assertThrows(PipelineTimeoutException.class, () -> pool.withPipeline(Duration.ofMillis(5), p -> {
                    throw new AssertionError("A timed-out callback must not execute");
                }));
                assertEquals(new WowoolPipelinePool.Metrics(1, 0, 1, 0, 2, false), pool.metrics());
            } finally {
                pool.release(held);
            }
            var failure = new IllegalArgumentException("callback failure");
            assertSame(failure,
                    assertThrows(IllegalArgumentException.class, () -> pool.withPipeline(Duration.ZERO, p -> {
                        throw failure;
                    })));
            assertEquals("Test.", pool.analyze("Test.", Duration.ZERO).text());
            assertEquals(new WowoolPipelinePool.Metrics(1, 1, 0, 0, 2, false), pool.metrics());
        }
    }

    @Test
    void interruptionRestoresFlagAndRemovesWaiter() throws Exception {
        assumeTrue(engine != null, "Requires a licensed native engine");
        try (var pool = engine.pool("dutch", 1)) {
            var held = pool.acquire();
            try {
                var waiter = new java.util.concurrent.FutureTask<Boolean>(() -> {
                    var failure = assertThrows(WowoolException.class, () -> pool.acquire());
                    assertInstanceOf(InterruptedException.class, failure.getCause());
                    return Thread.currentThread().isInterrupted();
                });
                Thread thread = Thread.startVirtualThread(waiter);
                awaitWaiters(pool, 1);
                thread.interrupt();
                assertTrue(waiter.get(5, TimeUnit.SECONDS));
                assertEquals(new WowoolPipelinePool.Metrics(1, 0, 1, 0, 0, false), pool.metrics());
            } finally {
                pool.release(held);
            }
        }
    }

    @Test
    void batchLimitsWaitingWorkersAndPreservesOrder() throws Exception {
        assumeTrue(engine != null, "Requires a licensed native engine");
        try (var pool = engine.pool("dutch", 2)) {
            List<String> texts = java.util.stream.IntStream.range(0, 256).mapToObj(i -> "Test " + i + ".").toList();
            var a = pool.acquire();
            var b = pool.acquire();
            var batch = new java.util.concurrent.FutureTask<>(() -> pool.analyzeBatch(texts));
            try {
                Thread.startVirtualThread(batch);
                awaitWaiters(pool, pool.capacity());
            } finally {
                pool.release(a);
                pool.release(b);
            }
            var docs = batch.get(15, TimeUnit.SECONDS);
            assertEquals(texts, docs.stream().map(WowoolDocument::text).toList());
            assertThrows(UnsupportedOperationException.class, docs::clear);
            assertEquals(2, pool.metrics().available());
        }
    }

    @Test
    void streamAndCollectionHaveDifferentEvaluationTimes() {
        assumeTrue(engine != null, "Requires a licensed native engine");
        try (var pool = engine.pool("dutch", 1)) {
            var lazy = pool.analyzeStream(Stream.of("Test."));
            var eager = pool.analyzeStream(List.of("Test."));
            pool.close();
            assertEquals("Test.", eager.findFirst().orElseThrow().text());
            assertThrows(IllegalStateException.class, lazy::findFirst);
        }
    }

    @Test
    @DisplayName("Verify concurrent batch analysis with Virtual Threads across pooled pipelines")
    void testConcurrentBatchAnalysis() {
        if (engine == null) {
            return;
        }

        try (WowoolPipelinePool pool = engine.pool("dutch", 4, "entity")) {
            List<String> texts = List.of("Jan Janssen woont in Amsterdam.",
                    "Willem-Alexander is koning der Nederlanden.", "Rotterdam is een belangrijke havenstad.",
                    "Philips heeft haar hoofdkantoor in Eindhoven.", "ASML is gevestigd in Veldhoven nabij Eindhoven.",
                    "De Universiteit Utrecht is opgericht in 1636.");

            List<WowoolDocument> docs = pool.analyzeBatch(texts);
            assertEquals(texts.size(), docs.size(), "All documents should be processed in batch");

            // Verify order preservation
            for (int i = 0; i < texts.size(); i++) {
                assertEquals(texts.get(i), docs.get(i).text(), "Batch analysis must preserve encounter order");
                assertTrue(docs.get(i).tokenCount() > 0, "Document must have tokens");
            }
        }
    }

    @Test
    @DisplayName("Verify stream processing from Stream<String> to Stream<WowoolDocument>")
    void testStreamProcessing() {
        if (engine == null) {
            return;
        }

        try (WowoolPipelinePool pool = engine.pool("dutch", 2, "entity")) {
            Stream<String> inputStream = Stream.of("Eerste testzin over Den Haag.", "Tweede testzin over Groningen.",
                    "Derde testzin over Maastricht.");

            List<WowoolDocument> results = pool.analyzeStream(inputStream).toList();
            assertEquals(3, results.size());
            assertEquals("Eerste testzin over Den Haag.", results.get(0).text());
            assertEquals("Tweede testzin over Groningen.", results.get(1).text());
            assertEquals("Derde testzin over Maastricht.", results.get(2).text());
        }
    }

    @Test
    @DisplayName("Verify asynchronous Virtual Thread execution with CompletableFuture")
    void testAsyncVirtualThreadAnalysis() throws Exception {
        if (engine == null) {
            return;
        }

        try (WowoolPipelinePool pool = engine.pool("dutch", 2, "entity")) {
            CompletableFuture<WowoolDocument> future = pool.analyzeAsync("Jan Janssen bezoekt Amsterdam.");
            assertNotNull(future);
            WowoolDocument doc = future.get();
            assertNotNull(doc);
            assertEquals("Jan Janssen bezoekt Amsterdam.", doc.text());
            assertTrue(doc.hasEntity("Person") || doc.hasEntity("City"));
        }
    }
}

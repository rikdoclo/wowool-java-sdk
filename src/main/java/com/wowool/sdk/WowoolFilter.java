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

import com.wowool.sdk.internal.ffi.WowoolNative;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Native C++ post-analysis concept whitelist filter wrapping
 * {@code tir_api_create_filter}, {@code tir_api_filter_process}, and
 * {@code tir_api_filter_info}. Prunes unselected concepts directly on the
 * native Blackboard prior to JSON serialization (supports both exact concept
 * names and regular expressions such as {@code "NP.*"}).
 *
 * @since 2.3.0
 */
public final class WowoolFilter implements AutoCloseable {

    private final List<String> allowedConcepts;
    private final MemorySegment filterPtr;
    private final ReentrantLock lock = new ReentrantLock();
    private boolean closed;

    private WowoolFilter(List<String> allowedConcepts, MemorySegment filterPtr) {
        this.allowedConcepts = allowedConcepts;
        this.filterPtr = filterPtr;
    }

    static WowoolFilter create(WowoolEngine engine, Collection<String> allowedConcepts) {
        Objects.requireNonNull(engine, "engine must not be null");
        Objects.requireNonNull(allowedConcepts, "allowedConcepts must not be null");
        if (allowedConcepts.isEmpty()) {
            throw new IllegalArgumentException("allowedConcepts must not be empty");
        }
        // Ensure parent engine is open and native symbols are initialized
        engine.nativePointer();

        List<String> normalized = allowedConcepts.stream().filter(s -> s != null && !s.isBlank()).map(String::trim)
                .toList();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("allowedConcepts must contain at least one non-blank concept URI");
        }

        // Native tir_api_get_result_json_buffer requires "Sentence" on the Blackboard
        // to serialize sentence containers; ensure it is always included natively.
        List<String> nativeFilterList = new ArrayList<>(normalized.size() + 1);
        boolean hasSentence = normalized.stream().anyMatch("Sentence"::equalsIgnoreCase);
        if (!hasSentence) {
            nativeFilterList.add("Sentence");
        }
        nativeFilterList.addAll(normalized);
        String filterExpression = String.join(",", nativeFilterList);

        try (Arena callArena = Arena.ofConfined()) {
            MemorySegment exInfo = WowoolNative.allocateExceptionInfo(callArena);
            MemorySegment ptr = WowoolNative.createFilter(filterExpression, callArena, exInfo);
            return new WowoolFilter(normalized, ptr);
        }
    }

    /**
     * Creates a native concept filter retaining only the specified concept URIs or
     * regex patterns on the Blackboard.
     *
     * @param engine
     *            Active {@link WowoolEngine}
     * @param allowedConcepts
     *            Concept URIs or regex patterns to retain (e.g., {@code "Person"},
     *            {@code "Company"})
     * @return Configured {@link WowoolFilter}
     */
    public static WowoolFilter of(WowoolEngine engine, String... allowedConcepts) {
        Objects.requireNonNull(allowedConcepts, "allowedConcepts must not be null");
        return create(engine, Arrays.asList(allowedConcepts));
    }

    /**
     * Creates a native concept filter retaining only the specified concept URIs or
     * regex patterns on the Blackboard.
     *
     * @param engine
     *            Active {@link WowoolEngine}
     * @param allowedConcepts
     *            Collection of concept URIs or regex patterns to retain
     * @return Configured {@link WowoolFilter}
     */
    public static WowoolFilter of(WowoolEngine engine, Collection<String> allowedConcepts) {
        return create(engine, allowedConcepts);
    }

    /**
     * Returns the immutable list of concept URIs or patterns retained by this
     * filter.
     *
     * @return Allowed concept URIs
     */
    public List<String> allowedConcepts() {
        return allowedConcepts;
    }

    /**
     * Returns the native filter metadata JSON emitted by
     * {@code tir_api_filter_info}.
     *
     * @return JSON string describing the native filter
     */
    public String info() {
        lock.lock();
        try {
            ensureOpen();
            try (Arena callArena = Arena.ofConfined()) {
                MemorySegment exInfo = WowoolNative.allocateExceptionInfo(callArena);
                return WowoolNative.getFilterInfo(filterPtr, callArena, exInfo);
            }
        } finally {
            lock.unlock();
        }
    }

    MemorySegment apply(MemorySegment resultPtr, MemorySegment exInfo) {
        lock.lock();
        try {
            ensureOpen();
            return WowoolNative.processFilter(filterPtr, resultPtr, exInfo);
        } finally {
            lock.unlock();
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("WowoolFilter has been closed.");
        }
    }

    @Override
    public void close() {
        lock.lock();
        try {
            if (closed) {
                return;
            }
            closed = true;
            try (Arena temp = Arena.ofConfined()) {
                MemorySegment exInfo = WowoolNative.allocateExceptionInfo(temp);
                WowoolNative.decRef(filterPtr, exInfo);
            }
        } finally {
            lock.unlock();
        }
    }
}

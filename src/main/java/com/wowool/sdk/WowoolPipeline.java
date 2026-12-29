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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wowool.sdk.internal.ffi.WowoolNative;
import com.wowool.sdk.internal.ffi.WowoolPaths;
import com.wowool.sdk.internal.json.WowoolJsonParser;
import com.wowool.sdk.model.WowoolDocument;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

/**
 * An instantiated Wowool analysis pipeline. Holds references to the native
 * analyzer, sequentially chained binary domains ({@code .dom}), and an optional
 * post-domain {@link WowoolFilter}. Executes sub-millisecond in-memory
 * linguistic analysis and returns typed {@link WowoolDocument} instances.
 */
public final class WowoolPipeline implements AutoCloseable {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final WowoolEngine engine;
    private final Path languagePath;
    private final AnalyzerOptions analyzerOptions;
    private final DomainOptions domainOptions;
    private final MemorySegment analyzerPtr;
    private final List<MemorySegment> domainPtrs;
    private final List<String> domainNames;
    private final WowoolFilter postFilter;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final ReentrantLock lock = new ReentrantLock();

    private WowoolPipeline(WowoolEngine engine, Path languagePath, AnalyzerOptions analyzerOptions,
            DomainOptions domainOptions, MemorySegment analyzerPtr, List<MemorySegment> domainPtrs,
            List<String> domainNames, WowoolFilter postFilter) {
        this.engine = engine;
        this.languagePath = languagePath;
        this.analyzerOptions = analyzerOptions;
        this.domainOptions = domainOptions;
        this.analyzerPtr = analyzerPtr;
        this.domainPtrs = domainPtrs;
        this.domainNames = domainNames;
        this.postFilter = postFilter;
    }

    static WowoolPipeline create(WowoolEngine engine, Path languagePath, List<String> domainNames) {
        return create(engine, languagePath, AnalyzerOptions.defaults(), domainNames, DomainOptions.defaults(), null);
    }

    static WowoolPipeline create(WowoolEngine engine, Path languagePath, AnalyzerOptions analyzerOptions,
            List<String> domainNames, DomainOptions domainOptions, WowoolFilter postFilter) {
        Objects.requireNonNull(analyzerOptions, "analyzerOptions must not be null");
        Objects.requireNonNull(domainOptions, "domainOptions must not be null");

        try (Arena callArena = Arena.ofConfined()) {
            MemorySegment exInfo = WowoolNative.allocateExceptionInfo(callArena);

            // 1. Create Analyzer with configured options
            String analyzerOptsJson;
            try {
                analyzerOptsJson = MAPPER.writeValueAsString(analyzerOptions.toNativeMap(languagePath));
            } catch (IOException e) {
                throw new WowoolException("Failed to serialize analyzer options: " + e.getMessage(), e);
            }
            MemorySegment analyzerPtr = WowoolNative.createAnalyzer(engine.nativePointer(), analyzerOptsJson, callArena,
                    exInfo);

            // 2. Load Domains with exception safety
            List<MemorySegment> domainPtrs = new ArrayList<>();
            List<String> resolvedDomainNames = new ArrayList<>();

            Map<String, String> domOptMap = domainOptions.toNativeMap();
            String domainOptsJson;
            if (domOptMap.isEmpty() && !analyzerOptions.profiler()) {
                domainOptsJson = "{}";
            } else {
                try {
                    Map<String, String> effectiveDomMap = new java.util.LinkedHashMap<>(domOptMap);
                    if (analyzerOptions.profiler() && !effectiveDomMap.containsKey("profiler")) {
                        effectiveDomMap.put("profiler", "true");
                    }
                    domainOptsJson = effectiveDomMap.isEmpty() ? "{}" : MAPPER.writeValueAsString(effectiveDomMap);
                } catch (IOException e) {
                    WowoolNative.decRef(analyzerPtr, exInfo);
                    throw new WowoolException("Failed to serialize domain options: " + e.getMessage(), e);
                }
            }

            try {
                if (domainNames != null) {
                    String langName = extractLanguageName(languagePath);
                    for (String domain : domainNames) {
                        if (domain == null || domain.isBlank()) {
                            continue;
                        }

                        Path domFile = WowoolPaths.resolveDomainFile(engine.config().wowoolRoot(), langName, domain)
                                .orElseThrow(() -> new WowoolException(
                                        "Domain file for '" + domain + "' (language: " + langName + ") not found in "
                                                + engine.config().wowoolRoot() + ". Probed directories: "
                                                + WowoolPaths.getModelSearchDirectories(engine.config().wowoolRoot())));

                        MemorySegment domainPtr = WowoolNative.loadDomain(engine.nativePointer(),
                                domFile.toAbsolutePath().toString(), domainOptsJson, callArena, exInfo);
                        domainPtrs.add(domainPtr);
                        resolvedDomainNames.add(domain);
                    }
                }

                return new WowoolPipeline(engine, languagePath, analyzerOptions, domainOptions, analyzerPtr,
                        Collections.unmodifiableList(domainPtrs), Collections.unmodifiableList(resolvedDomainNames),
                        postFilter);
            } catch (Throwable t) {
                // Clean up native resources on failure to avoid off-heap memory leaks
                for (MemorySegment dPtr : domainPtrs) {
                    try {
                        WowoolNative.decRef(dPtr, exInfo);
                    } catch (Throwable ignored) {
                    }
                }
                try {
                    WowoolNative.decRef(analyzerPtr, exInfo);
                } catch (Throwable ignored) {
                }
                throw (t instanceof RuntimeException re) ? re : new WowoolException("Failed to initialize pipeline", t);
            }
        }
    }

    /**
     * Analyzes the given text using the native C++ engine and configured domains.
     *
     * @param text
     *            The input text to analyze
     * @return A strongly typed {@link WowoolDocument}
     */
    public WowoolDocument analyze(String text) {
        return analyze(text, DocumentOptions.defaults(), null);
    }

    /**
     * Analyzes the given text with per-document options (such as {@code id},
     * {@code documentDate} temporal anchors, internal Blackboard trace capture, or
     * rule/lexicon profiling).
     *
     * @param text
     *            Input text to analyze
     * @param options
     *            Per-document options
     * @return Analyzed {@link WowoolDocument}
     * @since 2.3.0
     */
    public WowoolDocument analyze(String text, DocumentOptions options) {
        return analyze(text, options, null);
    }

    /**
     * Analyzes the given text with per-document options and an explicit native
     * post-analysis {@link WowoolFilter}.
     *
     * @param text
     *            Input text to analyze
     * @param options
     *            Per-document options
     * @param overrideFilter
     *            Optional native concept filter overriding any pipeline-attached
     *            filter
     * @return Analyzed {@link WowoolDocument}
     * @since 2.3.0
     */
    public WowoolDocument analyze(String text, DocumentOptions options, WowoolFilter overrideFilter) {
        DocumentOptions effectiveOpts = (options == null) ? DocumentOptions.defaults() : options;

        lock.lock();
        try {
            ensureOpen();
            String inputText = (text == null) ? "" : text;

            String docOptsJson;
            if (effectiveOpts.isDefault()) {
                docOptsJson = "{}";
            } else {
                try {
                    Map<String, String> docMap = effectiveOpts.toNativeMap();
                    docOptsJson = docMap.isEmpty() ? "{}" : MAPPER.writeValueAsString(docMap);
                } catch (IOException e) {
                    throw new WowoolException("Failed to serialize document options: " + e.getMessage(), e);
                }
            }

            try (Arena callArena = Arena.ofConfined()) {
                MemorySegment exInfo = WowoolNative.allocateExceptionInfo(callArena);

                // 1. Native linguistic analysis
                MemorySegment currentResultPtr = WowoolNative.analyzeDocument(analyzerPtr, inputText, docOptsJson,
                        callArena, exInfo);

                byte[] jsonBytes;
                String metadataJson = null;
                String internalJson = null;
                String profilingJson = null;

                try {
                    // 2. Pass result sequentially through loaded domains
                    for (MemorySegment domPtr : domainPtrs) {
                        MemorySegment nextPtr = WowoolNative.processDomain(domPtr, currentResultPtr, exInfo);
                        if (nextPtr.address() != currentResultPtr.address()) {
                            WowoolNative.decRef(currentResultPtr, exInfo);
                            currentResultPtr = nextPtr;
                        }
                    }

                    // 3. Capture internal Blackboard trace BEFORE optional post-filter if requested
                    if (effectiveOpts.captureInternalTrace()) {
                        byte[] intBytes = WowoolNative.getInternalResultJsonBytes(currentResultPtr, callArena, exInfo);
                        if (intBytes.length > 0) {
                            internalJson = new String(intBytes, StandardCharsets.UTF_8);
                        }
                    }

                    // 4. Optional native post-domain concept filter
                    WowoolFilter activeFilter = (overrideFilter != null) ? overrideFilter : postFilter;
                    if (activeFilter != null) {
                        MemorySegment filteredPtr = activeFilter.apply(currentResultPtr, exInfo);
                        if (filteredPtr.address() != currentResultPtr.address()) {
                            WowoolNative.decRef(currentResultPtr, exInfo);
                            currentResultPtr = filteredPtr;
                        }
                    }

                    // 5. Extract public JSON and optional metadata / profiling buffers
                    jsonBytes = WowoolNative.getResultJsonBytes(currentResultPtr, callArena, exInfo);

                    if (effectiveOpts.captureMetadata()) {
                        byte[] metaBytes = WowoolNative.getMetadataJsonBytes(currentResultPtr, callArena, exInfo);
                        if (metaBytes.length > 0) {
                            metadataJson = new String(metaBytes, StandardCharsets.UTF_8);
                        }
                    }

                    if (effectiveOpts.captureProfiling()) {
                        byte[] profBytes = WowoolNative.getProfilingJsonBytes(currentResultPtr, callArena, exInfo);
                        if (profBytes.length > 0) {
                            profilingJson = new String(profBytes, StandardCharsets.UTF_8);
                        }
                    }
                } finally {
                    WowoolNative.decRef(currentResultPtr, exInfo);
                }

                String rawJson = new String(jsonBytes, StandardCharsets.UTF_8);

                try {
                    return WowoolJsonParser.parse(inputText, rawJson, effectiveOpts.id().orElse(null), metadataJson,
                            internalJson, profilingJson);
                } catch (IOException e) {
                    throw new WowoolException("Failed to deserialize native Wowool JSON output: " + e.getMessage(), e);
                }
            }
        } finally {
            lock.unlock();
        }
    }

    public List<String> domainNames() {
        return domainNames;
    }

    public Path languagePath() {
        return languagePath;
    }

    /**
     * Returns the {@link AnalyzerOptions} used when constructing this pipeline.
     *
     * @return Configured {@link AnalyzerOptions}
     * @since 2.3.0
     */
    public AnalyzerOptions analyzerOptions() {
        return analyzerOptions;
    }

    /**
     * Returns the {@link DomainOptions} used when loading domains in this pipeline.
     *
     * @return Configured {@link DomainOptions}
     * @since 2.3.0
     */
    public DomainOptions domainOptions() {
        return domainOptions;
    }

    /**
     * Queries the native C++ analyzer ({@code tir_api_analyze_filename}) for the
     * exact canonical {@code .language} file opened on disk. Ideal for
     * cryptographic SHA-256 provenance verification.
     *
     * @return Canonical {@link Path} to the loaded language model file
     * @since 2.3.0
     */
    public Path resolvedAnalyzerFile() {
        lock.lock();
        try {
            ensureOpen();
            try (Arena callArena = Arena.ofConfined()) {
                MemorySegment exInfo = WowoolNative.allocateExceptionInfo(callArena);
                String fn = WowoolNative.getAnalyzerFilename(analyzerPtr, callArena, exInfo);
                if (fn == null || fn.isBlank()) {
                    return languagePath.toAbsolutePath().normalize();
                }
                return Path.of(fn).toAbsolutePath().normalize();
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * Queries the native C++ domain object ({@code tir_api_domain_filename}) for
     * the exact canonical {@code .dom} file opened on disk at the given cascade
     * index. Ideal for cryptographic SHA-256 provenance verification.
     *
     * @param domainIndex
     *            0-based index in the domain cascade
     * @return Canonical {@link Path} to the loaded {@code .dom} file
     * @since 2.3.0
     */
    public Path resolvedDomainFile(int domainIndex) {
        lock.lock();
        try {
            ensureOpen();
            if (domainIndex < 0 || domainIndex >= domainPtrs.size()) {
                throw new IndexOutOfBoundsException(
                        "Invalid domain index: " + domainIndex + " (domain count: " + domainPtrs.size() + ")");
            }
            try (Arena callArena = Arena.ofConfined()) {
                MemorySegment exInfo = WowoolNative.allocateExceptionInfo(callArena);
                String fn = WowoolNative.getDomainFilename(domainPtrs.get(domainIndex), callArena, exInfo);
                return Path.of(fn).toAbsolutePath().normalize();
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * Inspects the binary metadata and taxonomy of a loaded domain by index.
     *
     * @param domainIndex
     *            Index in the domain cascade (0-based)
     * @return JSON string containing concepts, taxonomy, and rules
     */
    public String domainInfo(int domainIndex) {
        lock.lock();
        try {
            ensureOpen();
            if (domainIndex < 0 || domainIndex >= domainPtrs.size()) {
                throw new IndexOutOfBoundsException(
                        "Invalid domain index: " + domainIndex + " (domain count: " + domainPtrs.size() + ")");
            }
            try (Arena callArena = Arena.ofConfined()) {
                MemorySegment exInfo = WowoolNative.allocateExceptionInfo(callArena);
                return WowoolNative.getDomainInfo(domainPtrs.get(domainIndex), exInfo);
            }
        } finally {
            lock.unlock();
        }
    }

    private void ensureOpen() {
        if (closed.get()) {
            throw new IllegalStateException("WowoolPipeline has been closed.");
        }
    }

    private static String extractLanguageName(Path langPath) {
        String fn = langPath.getFileName().toString();
        int at = fn.indexOf('@');
        if (at > 0) {
            return fn.substring(0, at);
        }
        int dot = fn.indexOf('.');
        if (dot > 0) {
            return fn.substring(0, dot);
        }
        return fn;
    }

    /**
     * Waits for analysis or domain inspection to finish before releasing native
     * handles.
     */
    @Override
    public void close() {
        lock.lock();
        try {
            if (closed.compareAndSet(false, true)) {
                try (Arena temp = Arena.ofConfined()) {
                    MemorySegment exInfo = WowoolNative.allocateExceptionInfo(temp);
                    for (MemorySegment domPtr : domainPtrs) {
                        WowoolNative.decRef(domPtr, exInfo);
                    }
                    WowoolNative.decRef(analyzerPtr, exInfo);
                }
            }
        } finally {
            lock.unlock();
        }
    }
}

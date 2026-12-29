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

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Primary entry point for the native Wowool C++ Engine via Project Panama (JEP
 * 454). Manages the native engine instance and serves as a factory for
 * {@link WowoolPipeline}s, {@link WowoolPipelinePool}s, {@link WowoolFilter}s,
 * {@link LanguageIdentifier}s, and {@link DomainCompiler}s. Implements
 * {@link AutoCloseable} for deterministic native memory management.
 */
public final class WowoolEngine implements AutoCloseable {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final WowoolConfig config;
    private final Arena engineArena;
    private final MemorySegment enginePtr;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    private WowoolEngine(WowoolConfig config, Arena engineArena, MemorySegment enginePtr) {
        this.config = config;
        this.engineArena = engineArena;
        this.enginePtr = enginePtr;
    }

    /**
     * Creates a new WowoolEngine using default discovery rules for license keys and
     * model directories.
     */
    public static WowoolEngine create() {
        return create(WowoolConfig.defaults());
    }

    /**
     * Creates a new WowoolEngine with an explicit commercial license key.
     */
    public static WowoolEngine create(String licenseKey) {
        return create(WowoolConfig.builder().licenseKey(licenseKey).build());
    }

    /**
     * Creates a new WowoolEngine using explicit configuration parameters.
     */
    public static WowoolEngine create(WowoolConfig config) {
        WowoolNative.ensureLoaded(config.dylibDir());

        Arena arena = Arena.ofShared();
        MemorySegment exInfo = WowoolNative.allocateExceptionInfo(arena);

        String engineOpts = "{\"license_key\":\"" + config.licenseKey() + "\"}";
        MemorySegment enginePtr = WowoolNative.createEngine(engineOpts, arena, exInfo);

        return new WowoolEngine(config, arena, enginePtr);
    }

    /**
     * Creates an analysis pipeline for the specified language and optional domain
     * models. Example: {@code engine.pipeline("dutch", "entity")}
     *
     * @param language
     *            Language name (e.g., "dutch", "english", "french", "german")
     * @param domains
     *            Optional domain names (e.g., "entity", "numbers", "sentiment") or
     *            paths to .dom files
     * @return A configured {@link WowoolPipeline}
     */
    public WowoolPipeline pipeline(String language, String... domains) {
        return createPipeline(language, Arrays.asList(domains));
    }

    /**
     * Creates an analysis pipeline with custom {@link AnalyzerOptions} (e.g.,
     * {@link AnalyzerOptions#allReadings()} or
     * {@link AnalyzerOptions#withProfiler()}).
     *
     * @param language
     *            Language name
     * @param analyzerOptions
     *            Analyzer configuration options
     * @param domains
     *            Optional domain names or {@code .dom} paths
     * @return A configured {@link WowoolPipeline}
     * @since 2.3.0
     */
    public WowoolPipeline pipeline(String language, AnalyzerOptions analyzerOptions, String... domains) {
        return createPipeline(language, analyzerOptions, Arrays.asList(domains), DomainOptions.defaults(), null);
    }

    /**
     * Creates an analysis pipeline with a list of domains.
     */
    public WowoolPipeline createPipeline(String language, List<String> domains) {
        return createPipeline(language, AnalyzerOptions.defaults(), domains, DomainOptions.defaults(), null);
    }

    /**
     * Creates an analysis pipeline with explicit {@link AnalyzerOptions} and
     * {@link DomainOptions}.
     *
     * @param language
     *            Language name
     * @param analyzerOptions
     *            Analyzer options
     * @param domains
     *            Domain list
     * @param domainOptions
     *            Domain loading options
     * @return Configured {@link WowoolPipeline}
     * @since 2.3.0
     */
    public WowoolPipeline createPipeline(String language, AnalyzerOptions analyzerOptions, List<String> domains,
            DomainOptions domainOptions) {
        return createPipeline(language, analyzerOptions, domains, domainOptions, null);
    }

    /**
     * Creates an analysis pipeline with explicit {@link AnalyzerOptions},
     * {@link DomainOptions}, and an optional native {@link WowoolFilter}.
     *
     * @param language
     *            Language name
     * @param analyzerOptions
     *            Analyzer options
     * @param domains
     *            Domain list
     * @param domainOptions
     *            Domain loading options
     * @param postFilter
     *            Optional native concept filter. The caller retains ownership and
     *            must keep it open for the lifetime of any pipeline using it.
     * @return Configured {@link WowoolPipeline}
     * @since 2.3.0
     */
    public WowoolPipeline createPipeline(String language, AnalyzerOptions analyzerOptions, List<String> domains,
            DomainOptions domainOptions, WowoolFilter postFilter) {
        ensureOpen();
        Path langFile = resolveOrInstallLanguage(language);
        return WowoolPipeline.create(this, langFile, analyzerOptions, domains, domainOptions, postFilter);
    }

    /**
     * Instantiates a {@link WowoolPipeline} from a parsed
     * {@link WowoolPipelineSpec}.
     *
     * @param spec
     *            Parsed pipeline specification
     * @return Configured {@link WowoolPipeline}
     * @since 2.3.0
     */
    public WowoolPipeline createPipeline(WowoolPipelineSpec spec) {
        Objects.requireNonNull(spec, "spec must not be null");
        DomainOptions domOpts = spec.analyzerOptions().profiler()
                ? DomainOptions.withProfiler()
                : DomainOptions.defaults();
        return createPipeline(spec.language(), spec.analyzerOptions(), spec.domains(), domOpts, null);
    }

    /**
     * Parses a CLI-style Wowool pipeline expression (e.g.,
     * {@code "dutch(disambiguate=false,hmm=false),entity"}) and immediately
     * instantiates the corresponding {@link WowoolPipeline}.
     *
     * @param spec
     *            Pipeline specification string
     * @return Configured {@link WowoolPipeline}
     * @since 2.3.0
     */
    public WowoolPipeline pipelineFromSpec(String spec) {
        ensureOpen();
        return createPipeline(WowoolPipelineSpec.parse(spec));
    }

    private Path resolveOrInstallLanguage(String language) {
        Optional<Path> langFileOpt = WowoolPaths.resolveLanguageFile(config.wowoolRoot(), language);
        if (langFileOpt.isEmpty()) {
            boolean autoInstall = Boolean.parseBoolean(System.getProperty("wowool.auto.install",
                    System.getenv().getOrDefault("WOWOOL_AUTO_INSTALL", "true")));
            boolean isCi = System.getenv("CI") != null || System.getenv("GITHUB_ACTIONS") != null;
            boolean allowInCi = Boolean.parseBoolean(System.getProperty("wowool.ci.install", "false"));

            if (autoInstall && (!isCi || allowInCi)) {
                try {
                    com.wowool.sdk.installer.WowoolInstaller.installLanguage(config.wowoolRoot(), language);
                    langFileOpt = WowoolPaths.resolveLanguageFile(config.wowoolRoot(), language);
                } catch (Exception ignored) {
                }
            }
        }

        return langFileOpt.orElseThrow(
                () -> new WowoolException("Language file for '" + language + "' not found under " + config.wowoolRoot()
                        + ". Probed directories: " + WowoolPaths.getModelSearchDirectories(config.wowoolRoot())));
    }

    /**
     * Lists all available language models discovered in the configured Wowool root
     * directory.
     *
     * @return List of language identifiers (e.g., "dutch (v3.2.7)")
     */
    public List<String> availableLanguages() {
        ensureOpen();
        return WowoolPaths.listAvailableLanguages(config.wowoolRoot());
    }

    /**
     * Lists all available domain models (.dom) for a given language discovered in
     * the configured Wowool root.
     *
     * @param language
     *            Language name to inspect (e.g. "dutch")
     * @return List of domain identifiers (e.g., "entity (v3.2.7)", "anonymizer
     *         (v3.2.7)")
     */
    public List<String> availableDomains(String language) {
        ensureOpen();
        return WowoolPaths.listAvailableDomains(config.wowoolRoot(), language);
    }

    /**
     * Creates a pooled pipeline instance for high-throughput multi-threaded
     * concurrent analysis.
     *
     * @param language
     *            Language name (e.g., "dutch", "english")
     * @param capacity
     *            Number of pipelines to maintain in pool
     * @param domains
     *            Optional domain names or .dom file paths
     * @return A thread-safe {@link WowoolPipelinePool}
     */
    public WowoolPipelinePool pool(String language, int capacity, String... domains) {
        return createPool(language, capacity, Arrays.asList(domains));
    }

    /**
     * Creates a pooled pipeline instance with custom {@link AnalyzerOptions}.
     *
     * @param language
     *            Language name
     * @param capacity
     *            Pool capacity
     * @param analyzerOptions
     *            Analyzer options
     * @param domains
     *            Optional domains
     * @return A thread-safe {@link WowoolPipelinePool}
     * @since 2.3.0
     */
    public WowoolPipelinePool pool(String language, int capacity, AnalyzerOptions analyzerOptions, String... domains) {
        return createPool(language, capacity, analyzerOptions, Arrays.asList(domains), DomainOptions.defaults());
    }

    /**
     * Creates a pooled pipeline instance for high-throughput multi-threaded
     * concurrent analysis.
     *
     * @param language
     *            Language name (e.g., "dutch", "english")
     * @param capacity
     *            Number of pipelines to maintain in pool
     * @param domains
     *            List of domains to cascade
     * @return A thread-safe {@link WowoolPipelinePool}
     */
    public WowoolPipelinePool createPool(String language, int capacity, List<String> domains) {
        ensureOpen();
        return new WowoolPipelinePool(this, language, capacity, domains);
    }

    /**
     * Creates a pooled pipeline instance with custom {@link AnalyzerOptions} and
     * {@link DomainOptions}.
     *
     * @param language
     *            Language name
     * @param capacity
     *            Pool capacity
     * @param analyzerOptions
     *            Analyzer options
     * @param domains
     *            Domains to cascade
     * @param domainOptions
     *            Domain loading options
     * @return A thread-safe {@link WowoolPipelinePool}
     * @since 2.3.0
     */
    public WowoolPipelinePool createPool(String language, int capacity, AnalyzerOptions analyzerOptions,
            List<String> domains, DomainOptions domainOptions) {
        ensureOpen();
        return new WowoolPipelinePool(this, language, capacity, analyzerOptions, domains, domainOptions);
    }

    /**
     * Creates a native post-analysis concept filter ({@code tir_api_create_filter})
     * retaining only the specified concept URIs.
     *
     * @param allowedConcepts
     *            Concept URIs to retain
     * @return Configured {@link WowoolFilter}
     * @since 2.3.0
     */
    public WowoolFilter filter(String... allowedConcepts) {
        ensureOpen();
        return WowoolFilter.of(this, allowedConcepts);
    }

    /**
     * Creates a native post-analysis concept filter ({@code tir_api_create_filter})
     * retaining only the specified concept URIs.
     *
     * @param allowedConcepts
     *            Concept URIs to retain
     * @return Configured {@link WowoolFilter}
     * @since 2.3.0
     */
    public WowoolFilter filter(Collection<String> allowedConcepts) {
        ensureOpen();
        return WowoolFilter.of(this, allowedConcepts);
    }

    /**
     * Evicts a specific domain from the native engine's internal
     * {@code DomainStore} cache ({@code tir_api_engine_release_domain}) so that a
     * recompiled {@code .dom} binary at the same path is loaded freshly on the next
     * pipeline initialization.
     *
     * @param domainNameOrPath
     *            Domain name or {@code .dom} file path
     * @since 2.3.0
     */
    public void releaseDomain(String domainNameOrPath) {
        ensureOpen();
        if (domainNameOrPath == null || domainNameOrPath.isBlank()) {
            throw new IllegalArgumentException("domainNameOrPath must not be null or blank.");
        }
        try (Arena callArena = Arena.ofConfined()) {
            MemorySegment exInfo = WowoolNative.allocateExceptionInfo(callArena);
            WowoolNative.releaseDomain(enginePtr, domainNameOrPath, callArena, exInfo);
        }
    }

    /**
     * Evicts a specific {@code .dom} file path from the native engine's internal
     * {@code DomainStore} cache ({@code tir_api_engine_release_domain}).
     *
     * @param domainFile
     *            Path to the {@code .dom} file
     * @since 2.3.0
     */
    public void releaseDomain(Path domainFile) {
        Objects.requireNonNull(domainFile, "domainFile must not be null");
        releaseDomain(domainFile.toAbsolutePath().normalize().toString());
    }

    /**
     * Purges all cached domains from the native engine's internal
     * {@code DomainStore} ({@code tir_api_engine_purge_domains}).
     *
     * @since 2.3.0
     */
    public void purgeDomains() {
        purgeDomains(null, null);
    }

    /**
     * Purges cached domains from the native engine's internal {@code DomainStore}
     * according to retention limits ({@code tir_api_engine_purge_domains}).
     *
     * @param keepCount
     *            Optional maximum number of domains to retain ({@code null} to
     *            omit)
     * @param maxIdleSeconds
     *            Optional maximum idle lifetime in seconds ({@code null} to omit)
     * @since 2.3.0
     */
    public void purgeDomains(Integer keepCount, Integer maxIdleSeconds) {
        ensureOpen();
        if (keepCount != null && keepCount < 0) {
            throw new IllegalArgumentException("keepCount must be >= 0, got: " + keepCount);
        }
        if (maxIdleSeconds != null && maxIdleSeconds < 0) {
            throw new IllegalArgumentException("maxIdleSeconds must be >= 0, got: " + maxIdleSeconds);
        }
        String optsJson;
        if (keepCount == null && maxIdleSeconds == null) {
            optsJson = "{}";
        } else {
            Map<String, Object> opts = new LinkedHashMap<>();
            if (keepCount != null) {
                opts.put("nrof_domains", keepCount);
            }
            if (maxIdleSeconds != null) {
                opts.put("life_time", maxIdleSeconds);
            }
            try {
                optsJson = MAPPER.writeValueAsString(opts);
            } catch (IOException e) {
                throw new WowoolException("Failed to serialize purge options: " + e.getMessage(), e);
            }
        }
        try (Arena callArena = Arena.ofConfined()) {
            MemorySegment exInfo = WowoolNative.allocateExceptionInfo(callArena);
            WowoolNative.purgeDomains(enginePtr, optsJson, callArena, exInfo);
        }
    }

    /**
     * Inspects a binary {@code .dom} file directly via
     * {@code tir_api_get_domain_concepts} and returns its sorted list of exported
     * public concept URIs without instantiating a pipeline.
     *
     * @param domFile
     *            Path to the {@code .dom} file
     * @return Immutable list of exported concept URIs
     * @since 2.3.0
     */
    public List<String> domainConcepts(Path domFile) {
        ensureOpen();
        Objects.requireNonNull(domFile, "domFile must not be null");
        Path normalized = domFile.toAbsolutePath().normalize();
        if (!Files.exists(normalized)) {
            throw new WowoolException("Domain file does not exist: " + normalized);
        }
        try (Arena callArena = Arena.ofConfined()) {
            MemorySegment exInfo = WowoolNative.allocateExceptionInfo(callArena);
            String json = WowoolNative.getDomainConceptsJson(normalized.toString(), callArena, exInfo);
            try {
                return WowoolJsonParser.parseStringList(json);
            } catch (IOException e) {
                throw new WowoolException("Failed to parse domain concepts JSON: " + e.getMessage(), e);
            }
        }
    }

    /**
     * Creates a new {@link LanguageIdentifier} for sub-millisecond language
     * identification.
     */
    public LanguageIdentifier languageIdentifier() {
        ensureOpen();
        return LanguageIdentifier.create(this);
    }

    /**
     * Creates a {@link DomainCompiler} to compile .wow / .woc rule files to binary
     * .dom files.
     */
    public DomainCompiler compiler() {
        ensureOpen();
        return new DomainCompiler(this);
    }

    /**
     * Retrieves the native engine runtime capabilities and version metadata as a
     * JSON string.
     */
    public String info() {
        ensureOpen();
        try (Arena callArena = Arena.ofConfined()) {
            MemorySegment exInfo = WowoolNative.allocateExceptionInfo(callArena);
            return WowoolNative.getEngineInfo(enginePtr, callArena, exInfo);
        }
    }

    /**
     * Alias for {@link #info()} exposing native C++ SDK version and runtime paths
     * ({@code tir_api_engine_info}).
     *
     * @return Native engine metadata JSON
     * @since 2.3.0
     */
    public String nativeEngineInfo() {
        return info();
    }

    /**
     * Retrieves registered languages and dictionaries in the native engine as a
     * JSON string.
     */
    public String languages() {
        ensureOpen();
        try (Arena callArena = Arena.ofConfined()) {
            MemorySegment exInfo = WowoolNative.allocateExceptionInfo(callArena);
            return WowoolNative.getEngineLanguages(enginePtr, callArena, exInfo);
        }
    }

    public WowoolConfig config() {
        return config;
    }

    public MemorySegment nativePointer() {
        ensureOpen();
        return enginePtr;
    }

    public Arena arena() {
        return engineArena;
    }

    private void ensureOpen() {
        if (closed.get()) {
            throw new IllegalStateException("WowoolEngine has been closed.");
        }
    }

    @Override
    public synchronized void close() {
        if (closed.compareAndSet(false, true)) {
            try (Arena temp = Arena.ofConfined()) {
                MemorySegment exInfo = WowoolNative.allocateExceptionInfo(temp);
                WowoolNative.decRef(enginePtr, exInfo);
            } finally {
                engineArena.close();
            }
        }
    }
}

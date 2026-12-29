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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wowool.sdk.internal.ffi.WowoolNative;
import com.wowool.sdk.rule.RuleSet;
import com.wowool.sdk.rule.WowoolRule;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Compiles Wowool rule source code (.wow / .woc) directly from Java into binary
 * domain files (.dom) or validates candidate rule syntax in-memory using the
 * native compiler ({@code tir_api_compile_domain}).
 */
public final class DomainCompiler {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final WowoolEngine engine;

    DomainCompiler(WowoolEngine engine) {
        this.engine = engine;
    }

    /**
     * Compiles inline Wowool rule source code into a binary .dom domain file.
     *
     * @param source
     *            Wowool rule source code (e.g., {@code "rule: { Person .. <'works'>
     *            } = EmploymentRelation;"})
     * @param outputFile
     *            Target binary domain file (.dom)
     * @param language
     *            Base language for morphology and tokenization (e.g., "dutch",
     *            "english")
     * @return {@link CompilationResult} containing status and compiler diagnostics
     */
    public CompilationResult compileSource(String source, Path outputFile, String language) {
        return compile(source, Collections.emptyList(), outputFile, language, CompilerOptions.defaults());
    }

    /**
     * Compiles inline Wowool rule source code using explicit
     * {@link CompilerOptions}.
     *
     * @param source
     *            Wowool rule source code
     * @param outputFile
     *            Target binary domain file (.dom)
     * @param language
     *            Base language
     * @param options
     *            Compiler options
     * @return {@link CompilationResult}
     * @since 2.3.0
     */
    public CompilationResult compileSource(String source, Path outputFile, String language, CompilerOptions options) {
        return compile(source, Collections.emptyList(), outputFile, language, options);
    }

    /**
     * Performs fast in-memory syntax and semantic validation of Wowool rule source
     * code ({@code parse_only=true}) without writing any {@code .dom} binary to
     * disk.
     *
     * @param source
     *            Candidate Wowool DSL source code
     * @param language
     *            Base language (e.g., "dutch", "english")
     * @return {@link CompilationResult} with {@code outputFile == null} and full
     *         compiler diagnostics
     * @since 2.3.0
     */
    public CompilationResult validateSource(String source, String language) {
        if (source == null || source.isBlank()) {
            throw new IllegalArgumentException("source must not be null or blank.");
        }
        Path tmpDir = Path.of(System.getProperty("java.io.tmpdir", "/tmp"));
        Path virtualTarget = tmpDir.resolve("wowool_validate_" + UUID.randomUUID() + ".dom");
        try {
            CompilationResult res = compile(source, Collections.emptyList(), virtualTarget, language,
                    CompilerOptions.parseOnlyOption());
            return new CompilationResult(res.success(), null, res.diagnostics(), res.rawJson());
        } finally {
            try {
                Files.deleteIfExists(virtualTarget);
                Files.deleteIfExists(Path.of(virtualTarget.toString() + "_inc"));
                Files.deleteIfExists(Path.of(virtualTarget.toString() + "_info"));
            } catch (IOException ignored) {
            }
        }
    }

    /**
     * Compiles one or more Wowool rule source files into a binary .dom domain file.
     *
     * @param inputFiles
     *            List of source files (.wow or .woc)
     * @param outputFile
     *            Target binary domain file (.dom)
     * @param language
     *            Base language for morphology and tokenization (e.g., "dutch",
     *            "english")
     * @return {@link CompilationResult} containing status and compiler diagnostics
     */
    public CompilationResult compileFiles(List<Path> inputFiles, Path outputFile, String language) {
        return compile(null, inputFiles, outputFile, language, CompilerOptions.defaults());
    }

    /**
     * Compiles a structured {@link WowoolRule} into a binary .dom domain file.
     *
     * @param rule
     *            The rule to compile
     * @param outputFile
     *            Target binary domain file (.dom)
     * @param language
     *            Base language for morphology and tokenization
     * @return {@link CompilationResult} containing status and compiler diagnostics
     */
    public CompilationResult compileRule(WowoolRule rule, Path outputFile, String language) {
        if (rule == null) {
            throw new IllegalArgumentException("rule must not be null.");
        }
        return compileSource(rule.toDsl(), outputFile, language);
    }

    /**
     * Compiles multiple structured {@link WowoolRule}s into a binary .dom domain
     * file.
     *
     * @param rules
     *            List of rules to compile
     * @param outputFile
     *            Target binary domain file (.dom)
     * @param language
     *            Base language for morphology and tokenization
     * @return {@link CompilationResult} containing status and compiler diagnostics
     */
    public CompilationResult compileRules(List<WowoolRule> rules, Path outputFile, String language) {
        return compileRules(rules, outputFile, language, false, true);
    }

    /**
     * Compiles multiple structured {@link WowoolRule}s into a binary .dom domain
     * file with custom flags.
     *
     * @param rules
     *            List of rules to compile
     * @param outputFile
     *            Target binary domain file (.dom)
     * @param language
     *            Base language for morphology and tokenization
     * @param strict
     *            Enable strict validation
     * @param force
     *            Force rebuild
     * @return {@link CompilationResult} containing status and compiler diagnostics
     */
    public CompilationResult compileRules(List<WowoolRule> rules, Path outputFile, String language, boolean strict,
            boolean force) {
        if (rules == null || rules.isEmpty()) {
            throw new IllegalArgumentException("rules must not be null or empty.");
        }
        String source = rules.stream().map(WowoolRule::toDsl).collect(Collectors.joining("\n\n", "", "\n"));
        return compile(source, Collections.emptyList(), outputFile, language, strict, force);
    }

    /**
     * Compiles an immutable {@link RuleSet} into a binary .dom domain file.
     *
     * @param ruleSet
     *            RuleSet to compile
     * @param outputFile
     *            Target binary domain file (.dom)
     * @param language
     *            Base language for morphology and tokenization
     * @return {@link CompilationResult} containing status and compiler diagnostics
     */
    public CompilationResult compileRules(RuleSet ruleSet, Path outputFile, String language) {
        if (ruleSet == null) {
            throw new IllegalArgumentException("ruleSet must not be null.");
        }
        return compileSource(ruleSet.toDsl(), outputFile, language);
    }

    /**
     * Compiles one or more structured {@link WowoolRule}s into a binary .dom domain
     * file.
     *
     * @param outputFile
     *            Target binary domain file (.dom)
     * @param language
     *            Base language for morphology and tokenization
     * @param rules
     *            Rules to compile
     * @return {@link CompilationResult} containing status and compiler diagnostics
     */
    public CompilationResult compileRules(Path outputFile, String language, WowoolRule... rules) {
        if (rules == null || rules.length == 0) {
            throw new IllegalArgumentException("rules must not be null or empty.");
        }
        return compileRules(Arrays.asList(rules), outputFile, language);
    }

    /**
     * Full compilation method supporting custom strictness and force flags.
     */
    public CompilationResult compile(String source, List<Path> inputFiles, Path outputFile, String language,
            boolean strict, boolean force) {
        CompilerOptions options = CompilerOptions.builder().strict(strict).force(force).build();
        return compile(source, inputFiles, outputFile, language, options);
    }

    /**
     * Full compilation method supporting rich {@link CompilerOptions} including
     * {@code parseOnly}, {@code unitTest}, {@code disablePluginCalls}, and
     * {@code threads}.
     *
     * @param source
     *            Optional inline rule source
     * @param inputFiles
     *            Optional list of input {@code .wow} files
     * @param outputFile
     *            Target {@code .dom} path
     * @param language
     *            Optional language name
     * @param options
     *            Compiler configuration options
     * @return {@link CompilationResult}
     * @since 2.3.0
     */
    public CompilationResult compile(String source, List<Path> inputFiles, Path outputFile, String language,
            CompilerOptions options) {
        // Ensure parent engine is still open
        engine.nativePointer();
        if (outputFile == null) {
            throw new IllegalArgumentException("outputFile must not be null.");
        }
        Objects.requireNonNull(options, "options must not be null.");

        Map<String, String> opts = new LinkedHashMap<>();
        opts.put("output_file", outputFile.toAbsolutePath().normalize().toString());
        opts.put("strict", String.valueOf(options.strict()));
        opts.put("force", String.valueOf(options.force()));
        if (options.parseOnly()) {
            opts.put("parse_only", "true");
        }
        if (options.unitTest()) {
            opts.put("unit_test", "true");
        }
        if (options.disablePluginCalls()) {
            opts.put("disable_plugin_calls", "true");
        }
        if (options.threads() != 4) {
            opts.put("threads", String.valueOf(options.threads()));
        }
        if (options.ignoreCodes() != 0) {
            opts.put("ignore_codes", String.valueOf(options.ignoreCodes()));
        }

        if (language != null && !language.isBlank()) {
            opts.put("language", language);
        }

        if (source != null && !source.isBlank()) {
            String b64 = Base64.getEncoder().encodeToString(source.getBytes(StandardCharsets.UTF_8));
            opts.put("wow_base64", b64);
        }

        if (inputFiles != null && !inputFiles.isEmpty()) {
            String joined = String.join(",",
                    inputFiles.stream().map(p -> p.toAbsolutePath().normalize().toString()).toList());
            opts.put("input_files", joined);
        }

        String jsonOpts;
        try {
            jsonOpts = MAPPER.writeValueAsString(opts);
        } catch (IOException e) {
            throw new WowoolException("Failed to serialize compiler options: " + e.getMessage(), e);
        }

        try (Arena callArena = Arena.ofConfined()) {
            MemorySegment exInfo = WowoolNative.allocateExceptionInfo(callArena);
            String rawJson = WowoolNative.compileDomain(jsonOpts, callArena, exInfo);

            boolean success = false;
            List<String> diagnostics = new ArrayList<>();

            try {
                JsonNode root = MAPPER.readTree(rawJson);
                success = root.path("return").asBoolean(false);

                JsonNode sink = root.path("sink");
                if (sink.isObject()) {
                    sink.fields().forEachRemaining(entry -> {
                        String fileKey = entry.getKey();
                        for (JsonNode err : entry.getValue()) {
                            String type = err.path("type").asText("info");
                            String msg = err.path("msg").asText();
                            int line = err.path("line").asInt(-1);
                            int col = err.path("column").asInt(-1);
                            if (line >= 0) {
                                diagnostics.add(String.format("[%s] %s:%d:%d %s", type, fileKey, line, col, msg));
                            } else {
                                diagnostics.add(String.format("[%s] %s: %s", type, fileKey, msg));
                            }
                        }
                    });
                }

                if (root.has("message")) {
                    diagnostics.add(root.path("message").asText());
                }
            } catch (Exception e) {
                diagnostics.add("Failed to parse compiler response: " + e.getMessage());
            }

            return new CompilationResult(success, outputFile, diagnostics, rawJson);
        }
    }
}

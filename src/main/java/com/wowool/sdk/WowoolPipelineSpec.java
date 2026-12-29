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
import com.wowool.sdk.internal.ffi.WowoolNative;
import com.wowool.sdk.internal.ffi.WowoolPaths;
import com.wowool.sdk.internal.json.WowoolJsonParser;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Parsed representation of a declarative Wowool CLI-style pipeline expression
 * (e.g., {@code "dutch(disambiguate=false,hmm=false),entity,dates"}), powered
 * by the native C++ parser ({@code tir_api_parse_pipeline}).
 *
 * @param language
 *            Primary language identifier (e.g., {@code "dutch"},
 *            {@code "english"})
 * @param analyzerOptions
 *            Parsed {@link AnalyzerOptions} extracted from language parameters
 * @param domains
 *            Ordered list of domain names or {@code .dom} paths
 * @param rawParsedJson
 *            Raw JSON AST returned by {@code tir_api_parse_pipeline}
 * @since 2.3.0
 */
public record WowoolPipelineSpec(String language, AnalyzerOptions analyzerOptions, List<String> domains,
        String rawParsedJson) {

    public WowoolPipelineSpec {
        Objects.requireNonNull(language, "language must not be null");
        analyzerOptions = (analyzerOptions == null) ? AnalyzerOptions.defaults() : analyzerOptions;
        domains = (domains == null || domains.isEmpty()) ? List.of() : List.copyOf(domains);
        rawParsedJson = (rawParsedJson == null) ? "[]" : rawParsedJson;
    }

    /**
     * Parses a Wowool pipeline specification string using the native C++ pipeline
     * parser ({@code tir_api_parse_pipeline}).
     *
     * @param spec
     *            Pipeline expression (e.g.,
     *            {@code "dutch(disambiguate=false,hmm=false),entity"})
     * @return Structured {@link WowoolPipelineSpec}
     */
    public static WowoolPipelineSpec parse(String spec) {
        if (spec == null || spec.isBlank()) {
            throw new IllegalArgumentException("Pipeline specification must not be null or blank.");
        }
        WowoolNative.ensureLoaded(WowoolPaths.resolveDylibDir());

        String rawJson;
        try (Arena callArena = Arena.ofConfined()) {
            MemorySegment exInfo = WowoolNative.allocateExceptionInfo(callArena);
            rawJson = WowoolNative.parsePipeline(spec.trim(), callArena, exInfo);
        }

        try {
            JsonNode array = WowoolJsonParser.readTree(rawJson);
            if (!array.isArray() || array.isEmpty()) {
                throw new WowoolException("Pipeline specification produced no components: " + spec);
            }

            JsonNode first = array.get(0);
            String language = first.path("original").asText("").trim();
            if (language.isEmpty()) {
                throw new WowoolException("Missing primary language in pipeline specification: " + spec);
            }

            AnalyzerOptions analyzerOpts = parseAnalyzerOptionsString(first.path("options").asText(""));

            List<String> domains = new ArrayList<>();
            for (int i = 1; i < array.size(); i++) {
                String domainName = array.get(i).path("original").asText("").trim();
                if (!domainName.isEmpty()) {
                    domains.add(domainName);
                }
            }

            return new WowoolPipelineSpec(language, analyzerOpts, domains, rawJson);
        } catch (IOException e) {
            throw new WowoolException("Failed to parse native pipeline JSON: " + e.getMessage(), e);
        }
    }

    private static AnalyzerOptions parseAnalyzerOptionsString(String optionsStr) {
        if (optionsStr == null || optionsStr.isBlank() || "{}".equals(optionsStr.trim())) {
            return AnalyzerOptions.defaults();
        }
        AnalyzerOptions.Builder builder = AnalyzerOptions.builder();
        List<String> pairs = splitTopLevelComma(optionsStr);
        for (String pair : pairs) {
            int eq = pair.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = unquote(pair.substring(0, eq).trim());
            String val = unquote(pair.substring(eq + 1).trim());
            switch (key) {
                case "disambiguate" -> builder.disambiguate(Boolean.parseBoolean(val));
                case "hmm" -> builder.hmm(Boolean.parseBoolean(val));
                case "anaphora" -> builder.anaphora(Boolean.parseBoolean(val));
                case "initial_date" -> builder.initialDate(val);
                case "date_order" -> builder.dateOrder(val);
                case "document_date_format" -> builder.documentDateFormat(val);
                case "profiler" -> builder.profiler(Boolean.parseBoolean(val));
                case "dbg" -> builder.debugFlags(val);
                default -> builder.customOption(key, val);
            }
        }
        return builder.build();
    }

    private static List<String> splitTopLevelComma(String s) {
        List<String> parts = new ArrayList<>();
        boolean inQuotes = false;
        char quoteChar = 0;
        int start = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c == '"' || c == '\'') && (i == 0 || s.charAt(i - 1) != '\\')) {
                if (!inQuotes) {
                    inQuotes = true;
                    quoteChar = c;
                } else if (c == quoteChar) {
                    inQuotes = false;
                }
            } else if (c == ',' && !inQuotes) {
                parts.add(s.substring(start, i));
                start = i + 1;
            }
        }
        if (start <= s.length()) {
            parts.add(s.substring(start));
        }
        return parts;
    }

    private static String unquote(String v) {
        if (v.length() >= 2 && ((v.startsWith("\"") && v.endsWith("\"")) || (v.startsWith("'") && v.endsWith("'")))) {
            return v.substring(1, v.length() - 1);
        }
        return v;
    }
}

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

import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable configuration options for initializing a native Wowool linguistic
 * analyzer ({@code tir_api_get_analyzer}).
 *
 * @param disambiguate
 *            Whether rule-based POS disambiguation is enabled (default
 *            {@code true}; set {@code false} together with {@code hmm=false} to
 *            retain all morphological readings)
 * @param hmm
 *            Whether Hidden Markov Model POS disambiguation is enabled (default
 *            {@code true})
 * @param anaphora
 *            Whether native anaphora resolution is enabled (default
 *            {@code true})
 * @param initialDate
 *            Optional fallback anchor date for {@code wow::resolve_date}
 * @param dateOrder
 *            Optional date component ordering ({@code "DMY"}, {@code "MDY"},
 *            {@code "YMD"})
 * @param documentDateFormat
 *            Optional output {@code strftime} format for resolved dates (e.g.,
 *            {@code "%Y-%m-%d"})
 * @param profiler
 *            Whether native C++ rule/lexicon profiling is enabled on this
 *            analyzer
 * @param debugFlags
 *            Optional native debug flag string (e.g., {@code "nofilter"})
 * @param customOptions
 *            Additional pass-through native option key-value pairs
 * @since 2.3.0
 */
public record AnalyzerOptions(boolean disambiguate, boolean hmm, boolean anaphora, Optional<String> initialDate,
        Optional<String> dateOrder, Optional<String> documentDateFormat, boolean profiler, Optional<String> debugFlags,
        Map<String, String> customOptions) {

    private static final AnalyzerOptions DEFAULTS = new AnalyzerOptions(true, true, true, Optional.empty(),
            Optional.empty(), Optional.empty(), false, Optional.empty(), Collections.emptyMap());

    private static final AnalyzerOptions ALL_READINGS = new AnalyzerOptions(false, false, true, Optional.empty(),
            Optional.empty(), Optional.empty(), false, Optional.empty(), Collections.emptyMap());

    public AnalyzerOptions {
        initialDate = (initialDate == null) ? Optional.empty() : initialDate;
        dateOrder = (dateOrder == null) ? Optional.empty() : dateOrder;
        documentDateFormat = (documentDateFormat == null) ? Optional.empty() : documentDateFormat;
        debugFlags = (debugFlags == null) ? Optional.empty() : debugFlags;
        customOptions = (customOptions == null || customOptions.isEmpty())
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(customOptions));
    }

    /**
     * Standard analyzer configuration (POS tagger, HMM, and anaphora enabled;
     * profiler disabled).
     *
     * @return Default {@link AnalyzerOptions}
     */
    public static AnalyzerOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Disables both rule-based POS disambiguation and HMM tagging so that all
     * morphological readings from {@code afst++} are preserved on each
     * {@link com.wowool.sdk.model.TokenSpan}.
     *
     * @return All-readings {@link AnalyzerOptions}
     */
    public static AnalyzerOptions allReadings() {
        return ALL_READINGS;
    }

    /**
     * Standard analyzer configuration with native C++ profiling enabled.
     *
     * @return Profiled {@link AnalyzerOptions}
     */
    public static AnalyzerOptions withProfiler() {
        return builder().profiler(true).build();
    }

    /**
     * Creates a new fluent builder initialized with default values.
     *
     * @return {@link Builder}
     */
    public static Builder builder() {
        return new Builder();
    }

    Map<String, String> toNativeMap(Path languagePath) {
        Objects.requireNonNull(languagePath, "languagePath must not be null");
        Map<String, String> map = new LinkedHashMap<>();
        map.put("language", languagePath.toAbsolutePath().toString());
        if (!disambiguate) {
            map.put("disambiguate", "false");
        }
        if (!hmm) {
            map.put("hmm", "false");
        }
        if (!anaphora) {
            map.put("anaphora", "false");
        }
        initialDate.ifPresent(d -> map.put("initial_date", d));
        dateOrder.ifPresent(o -> map.put("date_order", o));
        documentDateFormat.ifPresent(fmt -> map.put("document_date_format", fmt));
        if (profiler) {
            map.put("profiler", "true");
        }
        debugFlags.ifPresent(dbg -> {
            if (!dbg.isBlank()) {
                map.put("dbg", dbg);
            }
        });
        map.putAll(customOptions);
        return map;
    }

    /**
     * Fluent builder for {@link AnalyzerOptions}.
     */
    public static final class Builder {
        private boolean disambiguate = true;
        private boolean hmm = true;
        private boolean anaphora = true;
        private Optional<String> initialDate = Optional.empty();
        private Optional<String> dateOrder = Optional.empty();
        private Optional<String> documentDateFormat = Optional.empty();
        private boolean profiler = false;
        private Optional<String> debugFlags = Optional.empty();
        private final Map<String, String> customOptions = new LinkedHashMap<>();

        private Builder() {
        }

        public Builder disambiguate(boolean disambiguate) {
            this.disambiguate = disambiguate;
            return this;
        }

        public Builder hmm(boolean hmm) {
            this.hmm = hmm;
            return this;
        }

        public Builder anaphora(boolean anaphora) {
            this.anaphora = anaphora;
            return this;
        }

        public Builder initialDate(String initialDate) {
            this.initialDate = (initialDate == null || initialDate.isBlank())
                    ? Optional.empty()
                    : Optional.of(initialDate);
            return this;
        }

        public Builder dateOrder(String dateOrder) {
            this.dateOrder = (dateOrder == null || dateOrder.isBlank()) ? Optional.empty() : Optional.of(dateOrder);
            return this;
        }

        public Builder documentDateFormat(String documentDateFormat) {
            this.documentDateFormat = (documentDateFormat == null || documentDateFormat.isBlank())
                    ? Optional.empty()
                    : Optional.of(documentDateFormat);
            return this;
        }

        public Builder profiler(boolean profiler) {
            this.profiler = profiler;
            return this;
        }

        public Builder debugFlags(String debugFlags) {
            this.debugFlags = (debugFlags == null || debugFlags.isBlank()) ? Optional.empty() : Optional.of(debugFlags);
            return this;
        }

        public Builder customOption(String key, String value) {
            Objects.requireNonNull(key, "key must not be null");
            Objects.requireNonNull(value, "value must not be null");
            this.customOptions.put(key, value);
            return this;
        }

        public AnalyzerOptions build() {
            return new AnalyzerOptions(disambiguate, hmm, anaphora, initialDate, dateOrder, documentDateFormat,
                    profiler, debugFlags, customOptions);
        }
    }
}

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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Per-document analysis options passed to {@code tir_api_analyze_document} and
 * controlling optional diagnostic buffer extraction from the native Blackboard.
 *
 * @param id
 *            Optional unique document identifier stored on the Blackboard
 * @param documentDate
 *            Optional anchor date for relative temporal resolution
 *            ({@code wow::resolve_date}) without modifying input text
 * @param initialDate
 *            Optional fallback anchor date
 * @param dateOrder
 *            Optional date component ordering ({@code "DMY"}, {@code "MDY"},
 *            {@code "YMD"})
 * @param documentDateFormat
 *            Optional output {@code strftime} format for {@code abs_date}
 *            attributes (e.g., {@code "%Y-%m-%d"})
 * @param profiler
 *            Whether native C++ profiling is enabled for this document run
 * @param debugFlags
 *            Optional native debug flag string (e.g., {@code "nofilter"})
 * @param captureProfiling
 *            Whether to extract {@code profilingJson} and parse
 *            {@link com.wowool.sdk.model.ProfileReport}
 * @param captureInternalTrace
 *            Whether to extract {@code internalJson} and parse
 *            {@link com.wowool.sdk.model.InternalTrace} (including
 *            {@code deleted}/{@code filtered} concepts and all 6 matching
 *            streams)
 * @param captureMetadata
 *            Whether to extract {@code metadataJson} from the Blackboard
 * @param customOptions
 *            Additional pass-through native document options
 * @since 2.3.0
 */
public record DocumentOptions(Optional<String> id, Optional<String> documentDate, Optional<String> initialDate,
        Optional<String> dateOrder, Optional<String> documentDateFormat, boolean profiler, Optional<String> debugFlags,
        boolean captureProfiling, boolean captureInternalTrace, boolean captureMetadata,
        Map<String, String> customOptions) {

    private static final DocumentOptions DEFAULTS = new DocumentOptions(Optional.empty(), Optional.empty(),
            Optional.empty(), Optional.empty(), Optional.empty(), false, Optional.empty(), false, false, false,
            Collections.emptyMap());

    public DocumentOptions {
        id = (id == null) ? Optional.empty() : id;
        documentDate = (documentDate == null) ? Optional.empty() : documentDate;
        initialDate = (initialDate == null) ? Optional.empty() : initialDate;
        dateOrder = (dateOrder == null) ? Optional.empty() : dateOrder;
        documentDateFormat = (documentDateFormat == null) ? Optional.empty() : documentDateFormat;
        debugFlags = (debugFlags == null) ? Optional.empty() : debugFlags;
        customOptions = (customOptions == null || customOptions.isEmpty())
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(customOptions));
    }

    /**
     * Default per-document options with zero diagnostic capture overhead.
     *
     * @return Default {@link DocumentOptions}
     */
    public static DocumentOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Creates options setting an explicit document identifier.
     *
     * @param id
     *            Document identifier
     * @return {@link DocumentOptions}
     */
    public static DocumentOptions withId(String id) {
        return builder().id(id).build();
    }

    /**
     * Creates options configuring an ISO-8601 anchor date ({@code YYYY-MM-DD}) with
     * {@code date_order="YMD"} and {@code document_date_format="%Y-%m-%d"}.
     *
     * @param isoDate
     *            ISO-8601 date string (e.g., {@code "2025-05-15"})
     * @return {@link DocumentOptions}
     */
    public static DocumentOptions withIsoDate(String isoDate) {
        return builder().documentDate(isoDate).dateOrder("YMD").documentDateFormat("%Y-%m-%d").build();
    }

    /**
     * Creates options enabling full diagnostic capture (internal Blackboard trace,
     * rule/lexicon profiling, and document metadata).
     *
     * @return Full-diagnostics {@link DocumentOptions}
     */
    public static DocumentOptions fullDiagnostics() {
        return builder().profiler(true).captureProfiling(true).captureInternalTrace(true).captureMetadata(true).build();
    }

    public static Builder builder() {
        return new Builder();
    }

    boolean isDefault() {
        return this == DEFAULTS || this.equals(DEFAULTS);
    }

    Map<String, String> toNativeMap() {
        if (isDefault()) {
            return Collections.emptyMap();
        }
        Map<String, String> map = new LinkedHashMap<>();
        id.ifPresent(v -> map.put("id", v));
        documentDate.ifPresent(v -> map.put("document_date", v));
        initialDate.ifPresent(v -> map.put("initial_date", v));
        dateOrder.ifPresent(v -> map.put("date_order", v));
        documentDateFormat.ifPresent(v -> map.put("document_date_format", v));
        if (profiler || captureProfiling) {
            map.put("profiler", "true");
        }
        debugFlags.ifPresent(v -> {
            if (!v.isBlank()) {
                map.put("dbg", v);
            }
        });
        map.putAll(customOptions);
        return map;
    }

    /**
     * Fluent builder for {@link DocumentOptions}.
     */
    public static final class Builder {
        private Optional<String> id = Optional.empty();
        private Optional<String> documentDate = Optional.empty();
        private Optional<String> initialDate = Optional.empty();
        private Optional<String> dateOrder = Optional.empty();
        private Optional<String> documentDateFormat = Optional.empty();
        private boolean profiler = false;
        private Optional<String> debugFlags = Optional.empty();
        private boolean captureProfiling = false;
        private boolean captureInternalTrace = false;
        private boolean captureMetadata = false;
        private final Map<String, String> customOptions = new LinkedHashMap<>();

        private Builder() {
        }

        public Builder id(String id) {
            this.id = (id == null || id.isBlank()) ? Optional.empty() : Optional.of(id);
            return this;
        }

        public Builder documentDate(String documentDate) {
            this.documentDate = (documentDate == null || documentDate.isBlank())
                    ? Optional.empty()
                    : Optional.of(documentDate);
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

        public Builder captureProfiling(boolean captureProfiling) {
            this.captureProfiling = captureProfiling;
            if (captureProfiling) {
                this.profiler = true;
            }
            return this;
        }

        public Builder captureInternalTrace(boolean captureInternalTrace) {
            this.captureInternalTrace = captureInternalTrace;
            return this;
        }

        public Builder captureMetadata(boolean captureMetadata) {
            this.captureMetadata = captureMetadata;
            return this;
        }

        public Builder customOption(String key, String value) {
            Objects.requireNonNull(key, "key must not be null");
            Objects.requireNonNull(value, "value must not be null");
            this.customOptions.put(key, value);
            return this;
        }

        public DocumentOptions build() {
            return new DocumentOptions(id, documentDate, initialDate, dateOrder, documentDateFormat, profiler,
                    debugFlags, captureProfiling, captureInternalTrace, captureMetadata, customOptions);
        }
    }
}

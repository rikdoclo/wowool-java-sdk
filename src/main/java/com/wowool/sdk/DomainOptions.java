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
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable configuration options for loading native binary domain models
 * ({@code tir_api_load_domain}).
 *
 * @param cache
 *            Whether the native engine should cache this {@code .dom} in its
 *            internal {@code DomainStore} (default {@code true}; set
 *            {@code false} when frequently hot-reloading a compiled domain)
 * @param annotations
 *            Optional whitelist of concept URIs to expose from this domain
 * @param disablePluginCalls
 *            Whether native C++ plugin callbacks inside the domain should be
 *            disabled
 * @param profiler
 *            Whether native rule/lexicon profiling is enabled on this domain
 * @param customOptions
 *            Additional pass-through native domain options
 * @since 2.3.0
 */
public record DomainOptions(boolean cache, List<String> annotations, boolean disablePluginCalls, boolean profiler,
        Map<String, String> customOptions) {

    private static final DomainOptions DEFAULTS = new DomainOptions(true, List.of(), false, false,
            Collections.emptyMap());

    private static final DomainOptions UNCACHED = new DomainOptions(false, List.of(), false, false,
            Collections.emptyMap());

    public DomainOptions {
        annotations = (annotations == null || annotations.isEmpty()) ? List.of() : List.copyOf(annotations);
        customOptions = (customOptions == null || customOptions.isEmpty())
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(customOptions));
    }

    /**
     * Default domain loading configuration (caching enabled, all public concepts
     * exposed).
     *
     * @return Default {@link DomainOptions}
     */
    public static DomainOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Domain configuration bypassing the native {@code DomainStore} cache so that
     * freshly recompiled {@code .dom} binaries are always read from disk.
     *
     * @return Uncached {@link DomainOptions}
     */
    public static DomainOptions uncached() {
        return UNCACHED;
    }

    /**
     * Domain configuration with native rule/lexicon profiling enabled.
     *
     * @return Profiled {@link DomainOptions}
     */
    public static DomainOptions withProfiler() {
        return builder().profiler(true).build();
    }

    public static Builder builder() {
        return new Builder();
    }

    Map<String, String> toNativeMap() {
        if (this.equals(DEFAULTS)) {
            return Collections.emptyMap();
        }
        Map<String, String> map = new LinkedHashMap<>();
        if (!cache) {
            map.put("cache", "false");
        }
        if (!annotations.isEmpty()) {
            map.put("annotations", String.join(",", annotations));
        }
        if (disablePluginCalls) {
            map.put("disable_plugin_calls", "true");
        }
        if (profiler) {
            map.put("profiler", "true");
        }
        map.putAll(customOptions);
        return map;
    }

    /**
     * Fluent builder for {@link DomainOptions}.
     */
    public static final class Builder {
        private boolean cache = true;
        private List<String> annotations = List.of();
        private boolean disablePluginCalls = false;
        private boolean profiler = false;
        private final Map<String, String> customOptions = new LinkedHashMap<>();

        private Builder() {
        }

        public Builder cache(boolean cache) {
            this.cache = cache;
            return this;
        }

        public Builder annotations(List<String> annotations) {
            this.annotations = (annotations == null) ? List.of() : List.copyOf(annotations);
            return this;
        }

        public Builder disablePluginCalls(boolean disablePluginCalls) {
            this.disablePluginCalls = disablePluginCalls;
            return this;
        }

        public Builder profiler(boolean profiler) {
            this.profiler = profiler;
            return this;
        }

        public Builder customOption(String key, String value) {
            Objects.requireNonNull(key, "key must not be null");
            Objects.requireNonNull(value, "value must not be null");
            this.customOptions.put(key, value);
            return this;
        }

        public DomainOptions build() {
            return new DomainOptions(cache, annotations, disablePluginCalls, profiler, customOptions);
        }
    }
}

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

package com.wowool.sdk.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Per-rule or per-lexicon profiling entry emitted by the native Wowool C++
 * profiler ({@code tir_api_get_profiling_json_buffer}).
 *
 * @param sourceFile
 *            Rule source filename (e.g., {@code "17_company.wow"}) or
 *            {@code "lexicon:<dom_path>"}
 * @param line
 *            1-based line number in the source file (or {@code 0} for compiled
 *            lexicon FSTs)
 * @param triggered
 *            Number of times this rule was triggered
 * @param durationNanos
 *            Cumulative execution duration in nanoseconds
 * @param conceptHits
 *            Map of concept URI to match count produced at this location
 * @since 2.3.0
 */
public record RuleProfileEntry(String sourceFile, int line, int triggered, double durationNanos,
        Map<String, Integer> conceptHits) {

    public RuleProfileEntry {
        sourceFile = (sourceFile == null) ? "" : sourceFile;
        conceptHits = (conceptHits == null || conceptHits.isEmpty())
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(conceptHits));
    }

    /**
     * Checks whether this profiling entry measures a compiled lexicon FST lookup
     * rather than a pattern rule.
     *
     * @return {@code true} if {@code sourceFile} starts with {@code "lexicon:"}
     */
    public boolean isLexicon() {
        return sourceFile.startsWith("lexicon:");
    }

    /**
     * Total number of concept hits recorded at this location.
     *
     * @return Sum of concept hit counts
     */
    public int totalHits() {
        int sum = 0;
        for (int cnt : conceptHits.values()) {
            sum += cnt;
        }
        return sum;
    }
}

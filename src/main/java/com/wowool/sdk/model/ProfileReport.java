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
import java.util.List;
import java.util.Map;

/**
 * Structured per-document profiling report parsed from the native Wowool C++
 * profiler ({@code tir_api_get_profiling_json_buffer}).
 *
 * @param entries
 *            Per-rule and per-lexicon timing and trigger entries
 * @param overlappingMatches
 *            Diagnostic map of rules matching identical spans
 * @since 2.3.0
 */
public record ProfileReport(List<RuleProfileEntry> entries, Map<String, Object> overlappingMatches) {

    public ProfileReport {
        entries = (entries == null || entries.isEmpty()) ? List.of() : List.copyOf(entries);
        overlappingMatches = (overlappingMatches == null || overlappingMatches.isEmpty())
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(overlappingMatches));
    }

    /**
     * Total profiled duration in nanoseconds across all rules and lexicons.
     *
     * @return Cumulative nanoseconds
     */
    public double totalDurationNanos() {
        double sum = 0.0;
        for (RuleProfileEntry e : entries) {
            sum += e.durationNanos();
        }
        return sum;
    }

    /**
     * Total profiled duration in nanoseconds spent in pattern rules (excluding
     * lexicon FST lookups).
     *
     * @return Rule execution nanoseconds
     */
    public double totalRuleNanos() {
        double sum = 0.0;
        for (RuleProfileEntry e : entries) {
            if (!e.isLexicon()) {
                sum += e.durationNanos();
            }
        }
        return sum;
    }

    /**
     * Total profiled duration in nanoseconds spent in compiled lexicon FST lookups.
     *
     * @return Lexicon lookup nanoseconds
     */
    public double totalLexiconNanos() {
        double sum = 0.0;
        for (RuleProfileEntry e : entries) {
            if (e.isLexicon()) {
                sum += e.durationNanos();
            }
        }
        return sum;
    }

    /**
     * Total number of rule triggers across all profiled locations.
     *
     * @return Cumulative trigger count
     */
    public long totalTriggeredRules() {
        long sum = 0L;
        for (RuleProfileEntry e : entries) {
            sum += e.triggered();
        }
        return sum;
    }

    /**
     * Filters entries that were triggered at least once or recorded at least one
     * concept hit.
     *
     * @return Active profile entries
     */
    public List<RuleProfileEntry> activeEntries() {
        return entries.stream().filter(e -> e.triggered() > 0 || !e.conceptHits().isEmpty() || e.durationNanos() > 0.0)
                .toList();
    }
}

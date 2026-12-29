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
import java.util.Optional;

/**
 * Full internal C++ Blackboard trace captured via
 * {@code tir_api_get_internal_result_json_buffer}. Exposes both active and
 * deleted/filtered concepts alongside the six pre-computed matching streams
 * ({@code literal}, {@code lemma}, {@code normalized_literal},
 * {@code normalized_lemma}, {@code component}, {@code head}).
 *
 * @param concepts
 *            All concept spans recorded on the internal Blackboard
 * @param streams
 *            Map of stream type to serialized matching stream text
 * @since 2.3.0
 */
public record InternalTrace(List<InternalConceptSpan> concepts, Map<String, String> streams) {

    public InternalTrace {
        concepts = (concepts == null || concepts.isEmpty()) ? List.of() : List.copyOf(concepts);
        streams = (streams == null || streams.isEmpty())
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(streams));
    }

    /**
     * Returns all concepts that were suppressed by {@code wow::filter} rules.
     *
     * @return Immutable list of filtered concept spans
     */
    public List<InternalConceptSpan> filteredConcepts() {
        return concepts.stream().filter(InternalConceptSpan::filtered).toList();
    }

    /**
     * Returns all concepts marked as deleted on the Blackboard.
     *
     * @return Immutable list of deleted concept spans
     */
    public List<InternalConceptSpan> deletedConcepts() {
        return concepts.stream().filter(InternalConceptSpan::deleted).toList();
    }

    /**
     * Returns all concepts that remained active (not deleted) on the Blackboard.
     *
     * @return Immutable list of active concept spans
     */
    public List<InternalConceptSpan> activeConcepts() {
        return concepts.stream().filter(c -> !c.deleted()).toList();
    }

    /**
     * Filters internal concepts by URI (case-insensitive), including deleted or
     * filtered ones.
     *
     * @param uri
     *            Concept URI
     * @return Matching internal concept spans
     */
    public List<InternalConceptSpan> concepts(String uri) {
        if (uri == null || uri.isBlank()) {
            return List.of();
        }
        return concepts.stream().filter(c -> c.is(uri)).toList();
    }

    /**
     * Retrieves one of the native matching streams by type (e.g.,
     * {@code "literal"}, {@code "lemma"}, {@code "normalized_literal"},
     * {@code "normalized_lemma"}, {@code "component"}, {@code "head"}).
     *
     * @param streamType
     *            Matching stream identifier
     * @return Optional stream content
     */
    public Optional<String> stream(String streamType) {
        if (streamType == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(streams.get(streamType));
    }
}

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

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Represents a segmented sentence with dual UTF-16/UTF-8 offsets, sentence
 * attributes (such as {@code header}), tokens, and entities.
 *
 * @param beginOffset
 *            UTF-16 character start offset within the document (inclusive)
 * @param endOffset
 *            UTF-16 character end offset within the document (exclusive)
 * @param beginByteOffset
 *            UTF-8 byte start offset within the document (inclusive)
 * @param endByteOffset
 *            UTF-8 byte end offset within the document (exclusive)
 * @param text
 *            The exact sentence text
 * @param tokens
 *            Ordered list of tokens within this sentence
 * @param entities
 *            Extracted entities within this sentence
 * @param attributes
 *            Sentence-level attributes (e.g., {@code header})
 */
public record SentenceSpan(int beginOffset, int endOffset, int beginByteOffset, int endByteOffset, String text,
        List<TokenSpan> tokens, List<EntitySpan> entities, Map<String, Object> attributes) implements Annotation {

    public SentenceSpan {
        tokens = (tokens == null) ? Collections.emptyList() : Collections.unmodifiableList(tokens);
        entities = (entities == null) ? Collections.emptyList() : Collections.unmodifiableList(entities);
        attributes = (attributes == null || attributes.isEmpty())
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
    }

    /**
     * Backwards-compatible constructor preserving the 2.2.0 signature.
     *
     * @param beginOffset
     *            Character start offset
     * @param endOffset
     *            Character end offset
     * @param text
     *            Sentence text
     * @param tokens
     *            Sentence tokens
     * @param entities
     *            Sentence entities
     */
    public SentenceSpan(int beginOffset, int endOffset, String text, List<TokenSpan> tokens,
            List<EntitySpan> entities) {
        this(beginOffset, endOffset, beginOffset, endOffset, text, tokens, entities, Collections.emptyMap());
    }

    /**
     * Returns an unmodifiable list of all annotations (both tokens and entities)
     * within this sentence, sorted by character offset.
     *
     * @return All annotations within this sentence in document order
     */
    public List<Annotation> annotations() {
        List<Annotation> all = new ArrayList<>(tokens.size() + entities.size());
        all.addAll(tokens);
        all.addAll(entities);
        all.sort(Comparator.comparingInt(Annotation::beginOffset).thenComparingInt(Annotation::endOffset));
        return Collections.unmodifiableList(all);
    }

    /**
     * Filters all entities in this sentence matching a specific concept URI
     * (case-insensitive).
     *
     * @param uri
     *            Concept URI (e.g., "Person", "City")
     * @return Matching entities within this sentence
     */
    public List<EntitySpan> entities(String uri) {
        if (uri == null || uri.isBlank()) {
            return Collections.emptyList();
        }
        return entities.stream().filter(e -> e.is(uri)).toList();
    }

    /**
     * Checks if this sentence contains at least one entity matching the specified
     * concept URI.
     *
     * @param uri
     *            Concept URI
     * @return true if present, false otherwise
     */
    public boolean hasEntity(String uri) {
        return entities.stream().anyMatch(e -> e.is(uri));
    }

    /**
     * Retrieves the first string value of a sentence-level attribute if present.
     *
     * @param key
     *            Attribute key
     * @return Optional string value
     * @since 2.3.0
     */
    public Optional<String> firstAttribute(String key) {
        Object val = attributes.get(key);
        if (val instanceof List<?> list && !list.isEmpty()) {
            return Optional.of(String.valueOf(list.getFirst()));
        }
        if (val != null) {
            return Optional.of(String.valueOf(val));
        }
        return Optional.empty();
    }

    /**
     * Checks whether this sentence was flagged as a document header by the native
     * analyzer.
     *
     * @return {@code true} if {@code header="true"}
     * @since 2.3.0
     */
    public boolean isHeader() {
        return firstAttribute("header").map("true"::equalsIgnoreCase).orElse(false);
    }

    /**
     * Number of tokens within this sentence.
     */
    public int tokenCount() {
        return tokens.size();
    }

    /**
     * Number of entities within this sentence.
     */
    public int entityCount() {
        return entities.size();
    }
}

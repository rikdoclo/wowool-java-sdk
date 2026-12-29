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
 * Represents a concept annotation captured on the internal C++ Blackboard
 * before final output filtering, including non-destructive deletion and
 * {@code wow::filter} suppression flags.
 *
 * @param uri
 *            Concept URI or internal operator name (e.g., "City", "VP",
 *            "wow::filter...")
 * @param literal
 *            Surface text covered by this span
 * @param beginOffset
 *            UTF-16 character start offset (inclusive)
 * @param endOffset
 *            UTF-16 character end offset (exclusive)
 * @param beginByteOffset
 *            UTF-8 byte start offset (inclusive)
 * @param endByteOffset
 *            UTF-8 byte end offset (exclusive)
 * @param attributes
 *            Concept attributes
 * @param deleted
 *            {@code true} if marked as deleted on the Blackboard
 * @param filtered
 *            {@code true} if suppressed by a {@code wow::filter} rule
 * @param imported
 *            {@code true} if marked as an imported/exposed domain concept
 * @since 2.3.0
 */
public record InternalConceptSpan(String uri, String literal, int beginOffset, int endOffset, int beginByteOffset,
        int endByteOffset, Map<String, Object> attributes, boolean deleted, boolean filtered, boolean imported) {

    public InternalConceptSpan {
        attributes = (attributes == null || attributes.isEmpty())
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
    }

    /**
     * Checks if this concept matches the expected URI (case-insensitive).
     *
     * @param expectedUri
     *            Target concept URI
     * @return {@code true} if matching
     */
    public boolean is(String expectedUri) {
        return uri != null && uri.equalsIgnoreCase(expectedUri);
    }

    /**
     * Checks whether this entry represents an internal {@code wow::filter} operator
     * marker.
     *
     * @return {@code true} if the URI starts with {@code "wow::filter"}
     */
    public boolean isFilterOperator() {
        return uri != null && uri.startsWith("wow::filter");
    }

    /**
     * Retrieves the first string value of an attribute if present.
     *
     * @param key
     *            Attribute key
     * @return Optional string value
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
     * Retrieves an attribute as an immutable list of strings.
     *
     * @param key
     *            Attribute key
     * @return Immutable list of values, or empty list if absent
     */
    public List<String> getListAttribute(String key) {
        Object val = attributes.get(key);
        if (val instanceof List<?> list) {
            return list.stream().map(String::valueOf).toList();
        }
        if (val != null) {
            return List.of(String.valueOf(val));
        }
        return Collections.emptyList();
    }
}

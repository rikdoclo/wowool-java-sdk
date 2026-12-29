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

import java.util.List;
import java.util.Objects;

/**
 * Represents a single morphological reading and optional recursive compound
 * decomposition tree produced by the native Wowool morphological finite-state
 * transducer ({@code afst++}).
 *
 * @param lemma
 *            Dictionary base form (lemma / stem)
 * @param pos
 *            Part-of-Speech tag (e.g., "Nn-Sg", "V-Pres", "Prop-Std")
 * @param properties
 *            Morphological properties (e.g., "compound", "guesser", "giv",
 *            "fam", "3p", "sg")
 * @param components
 *            Recursive sub-morphemes when this reading represents a decomposed
 *            compound word
 * @since 2.3.0
 */
public record Morpheme(String lemma, String pos, List<String> properties, List<Morpheme> components) {

    public Morpheme {
        Objects.requireNonNull(lemma, "lemma must not be null");
        pos = (pos == null) ? "" : pos;
        properties = (properties == null || properties.isEmpty()) ? List.of() : List.copyOf(properties);
        components = (components == null || components.isEmpty()) ? List.of() : List.copyOf(components);
    }

    /**
     * Convenience constructor for a simplex morpheme without extra properties or
     * compound components.
     *
     * @param lemma
     *            Dictionary base form
     * @param pos
     *            Part-of-Speech tag
     */
    public Morpheme(String lemma, String pos) {
        this(lemma, pos, List.of(), List.of());
    }

    /**
     * Checks whether this reading is a decomposed compound word.
     *
     * @return {@code true} if compound components or the {@code "compound"}
     *         property are present
     */
    public boolean isCompound() {
        return !components.isEmpty() || properties.contains("compound");
    }

    /**
     * Checks whether this reading was produced by the morphological guesser rather
     * than an exact dictionary entry.
     *
     * @return {@code true} if the {@code "guesser"} property is present
     */
    public boolean isGuessed() {
        return properties.contains("guesser");
    }

    /**
     * Checks whether a specific morphological property tag is present.
     *
     * @param property
     *            Property tag (e.g., "giv", "fam", "gen", "prefix")
     * @return {@code true} if present
     */
    public boolean hasProperty(String property) {
        return property != null && properties.contains(property);
    }

    /**
     * Returns the grammatical head morpheme (rightmost leaf component for
     * right-headed Germanic compounds, or {@code this} for simplex words).
     *
     * @return Head morpheme
     */
    public Morpheme head() {
        return components.isEmpty() ? this : components.getLast().head();
    }
}

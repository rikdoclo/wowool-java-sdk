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
import java.util.List;
import java.util.Optional;

/**
 * Represents an individual word/punctuation token with dual UTF-16/UTF-8
 * offsets, token flags, and lossless morphological readings (including
 * recursive compound decompositions).
 *
 * @param literal
 *            The raw textual representation of the token
 * @param lemma
 *            The primary dictionary base form (lemma)
 * @param pos
 *            The primary Part-of-Speech tag (e.g., "V-Pres", "Prop-Std",
 *            "Nn-Sg")
 * @param stem
 *            Primary morphological stem (aligned with {@code lemma}; use
 *            {@link #morphProperties()} for morphological property tags)
 * @param beginOffset
 *            UTF-16 character start offset within the document (inclusive)
 * @param endOffset
 *            UTF-16 character end offset within the document (exclusive)
 * @param beginByteOffset
 *            UTF-8 byte start offset within the document (inclusive)
 * @param endByteOffset
 *            UTF-8 byte end offset within the document (exclusive)
 * @param flags
 *            Token-level orthographic/tokenizer flags (e.g., "init-cap",
 *            "init-token")
 * @param morphology
 *            All preserved morphological readings (including compound trees)
 */
public record TokenSpan(String literal, String lemma, String pos, String stem, int beginOffset, int endOffset,
        int beginByteOffset, int endByteOffset, List<String> flags, List<Morpheme> morphology) implements Annotation {

    public TokenSpan {
        flags = (flags == null) ? Collections.emptyList() : Collections.unmodifiableList(flags);
        morphology = (morphology == null) ? Collections.emptyList() : List.copyOf(morphology);
    }

    /**
     * Backwards-compatible constructor preserving the 2.2.0 signature.
     *
     * @param literal
     *            Raw token text
     * @param lemma
     *            Primary lemma
     * @param pos
     *            Primary POS tag
     * @param stem
     *            Primary stem
     * @param beginOffset
     *            Character start offset
     * @param endOffset
     *            Character end offset
     * @param flags
     *            Token flags
     */
    public TokenSpan(String literal, String lemma, String pos, String stem, int beginOffset, int endOffset,
            List<String> flags) {
        this(literal, lemma, pos, stem, beginOffset, endOffset, beginOffset, endOffset, flags,
                (lemma != null || pos != null)
                        ? List.of(new Morpheme(lemma != null ? lemma : "", pos, List.of(), List.of()))
                        : List.of());
    }

    /**
     * Surface text of this token (alias for {@link #literal()}).
     *
     * @return Raw text of this token
     */
    public String text() {
        return literal;
    }

    /**
     * Checks if a specific linguistic flag is present on this token.
     *
     * @param flag
     *            Flag name (e.g., "init-cap")
     * @return true if present, false otherwise
     */
    public boolean hasFlag(String flag) {
        return flags.contains(flag);
    }

    /**
     * Returns the primary (first) morphological reading if present.
     *
     * @return Optional primary {@link Morpheme}
     * @since 2.3.0
     */
    public Optional<Morpheme> primaryMorpheme() {
        return morphology.isEmpty() ? Optional.empty() : Optional.of(morphology.getFirst());
    }

    /**
     * Returns the morphological property tags of the primary reading (e.g.,
     * {@code "compound"}, {@code "guesser"}, {@code "giv"}, {@code "fam"}).
     *
     * @return Immutable list of morphological properties
     * @since 2.3.0
     */
    public List<String> morphProperties() {
        return morphology.isEmpty() ? List.of() : morphology.getFirst().properties();
    }

    /**
     * Returns the compound decomposition sub-morphemes of the primary reading, or
     * an empty list for simplex tokens.
     *
     * @return Immutable list of compound components
     * @since 2.3.0
     */
    public List<Morpheme> components() {
        return morphology.isEmpty() ? List.of() : morphology.getFirst().components();
    }

    /**
     * Checks whether the primary reading of this token is a decomposed compound.
     *
     * @return {@code true} if compound
     * @since 2.3.0
     */
    public boolean isCompound() {
        return !morphology.isEmpty() && morphology.getFirst().isCompound();
    }

    /**
     * Checks whether multiple morphological readings were retained on this token
     * (e.g., when POS/HMM disambiguation is disabled).
     *
     * @return {@code true} if {@code morphology.size() > 1}
     * @since 2.3.0
     */
    public boolean isAmbiguous() {
        return morphology.size() > 1;
    }
}

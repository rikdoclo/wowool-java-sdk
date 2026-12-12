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

import com.wowool.sdk.model.Annotation;
import com.wowool.sdk.model.EntitySpan;
import com.wowool.sdk.model.SentenceSpan;
import com.wowool.sdk.model.TokenSpan;
import com.wowool.sdk.model.WowoolDocument;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModelAndConfigTest {

    @Test
    @DisplayName("Test WowoolConfig builder and manual property injection")
    void testConfigBuilder() {
        Path mockDylib = Path.of("/opt/custom/lib");
        Path mockRoot = Path.of("/opt/custom/models");

        WowoolConfig config = WowoolConfig.builder().licenseKey("secret-test-key").dylibDir(mockDylib)
                .wowoolRoot(mockRoot).build();

        assertEquals("secret-test-key", config.licenseKey());
        assertFalse(config.toString().contains(config.licenseKey()));
        assertTrue(config.toString().contains("licenseKey=[REDACTED]"));
        assertEquals(mockDylib, config.dylibDir());
        assertEquals(mockRoot, config.wowoolRoot());
    }

    @Test
    @DisplayName("Test WowoolDocument and Span records data integrity")
    void testDocumentAndSpanModels() {
        TokenSpan t1 = new TokenSpan("Jan", "jan", "N(prop)", "jan", 0, 3, List.of("init-cap"));
        TokenSpan t2 = new TokenSpan("Janssen", "janssen", "N(prop)", "janssen", 4, 11, List.of("init-cap"));

        EntitySpan e1 = new EntitySpan("Person", "Jan Janssen", 0, 11,
                Map.of("gender", "male", "canonical", "Jan Janssen"));
        EntitySpan e2 = new EntitySpan("City", "Amsterdam", 21, 30, Map.of("country", "Netherlands"));

        SentenceSpan s1 = new SentenceSpan(0, 31, "Jan Janssen woont in Amsterdam.", List.of(t1, t2), List.of(e1, e2));

        WowoolDocument doc = new WowoolDocument("Jan Janssen woont in Amsterdam.", "dutch", List.of(s1),
                List.of(e1, e2), List.of(t1, t2), "{}");

        assertEquals("Jan Janssen woont in Amsterdam.", doc.text());
        assertEquals("dutch", doc.language());
        assertEquals(1, doc.sentenceCount());
        assertEquals(2, doc.tokenCount());
        assertEquals(2, doc.entityCount());

        List<EntitySpan> persons = doc.entities("Person");
        assertEquals(1, persons.size());
        EntitySpan person = persons.getFirst();
        assertEquals("Jan Janssen", person.literal());
        assertEquals("Jan Janssen", person.canonical());
        assertTrue(person.hasAttribute("gender"));
        assertFalse(person.hasAttribute("non_existent"));
        assertEquals(Optional.of("male"), person.firstAttribute("gender"));
        assertEquals(List.of("male"), person.getListAttribute("gender"));
        assertEquals("male", person.getAttribute("gender"));
        assertEquals(11, person.length());

        Optional<EntitySpan> city = doc.findFirst("City");
        assertTrue(city.isPresent());
        assertEquals("Amsterdam", city.get().literal());
        assertEquals("Amsterdam", city.get().canonical());
        assertEquals("Netherlands", city.get().getAttribute("country"));

        assertTrue(t1.hasFlag("init-cap"));
        assertFalse(t1.hasFlag("non-existent-flag"));

        // Spatial queries
        List<EntitySpan> subEntities = doc.entitiesBetween(0, 15);
        assertEquals(1, subEntities.size());
        assertEquals("Person", subEntities.getFirst().uri());

        List<TokenSpan> personTokens = doc.tokensFor(person);
        assertEquals(2, personTokens.size());
        assertEquals("Jan", personTokens.get(0).literal());
        assertEquals("Janssen", personTokens.get(1).literal());
    }

    @Test
    @DisplayName("Test WowoolJsonParser with direct attribute conversion")
    void testJsonParserDirectAttributes() throws Exception {
        String mockJson = """
                {
                  "language": "dutch",
                  "sentences": [
                    [0, 0, 31, [
                      [2, 0, 11, "Person", {"gender": ["male"], "canonical": ["Jan Janssen"]}],
                      [3, 0, 3, "Jan", ["init-cap"], [["jan", "N(prop)", "jan"]]],
                      [3, 4, 11, "Janssen", ["init-cap"], [["janssen", "N(prop)", "janssen"]]]
                    ]]
                  ]
                }
                """;

        var doc = com.wowool.sdk.internal.json.WowoolJsonParser.parse("Jan Janssen woont in Amsterdam.", mockJson);
        assertEquals("dutch", doc.language());
        assertEquals(1, doc.sentenceCount());
        assertEquals(1, doc.entityCount());
        assertEquals(2, doc.tokenCount());

        EntitySpan p = doc.entities().getFirst();
        assertEquals("Person", p.uri());
        assertEquals("Jan Janssen", p.canonical());
        assertEquals(Optional.of("male"), p.firstAttribute("gender"));
        assertEquals(List.of("male"), p.getListAttribute("gender"));
    }

    @Test
    @DisplayName("Test CompilationResult record")
    void testCompilationResult() {
        CompilationResult ok = new CompilationResult(true, Path.of("/tmp/rule.dom"), List.of("Compiled successfully"),
                "{}");
        assertTrue(ok.success());
        assertEquals(Path.of("/tmp/rule.dom"), ok.outputFile());
        assertFalse(ok.diagnostics().isEmpty());

        CompilationResult failed = new CompilationResult(false, null, List.of("Syntax error on line 1"), "{}");
        assertFalse(failed.success());
        assertNull(failed.outputFile());
        assertEquals("Syntax error on line 1", failed.diagnostics().getFirst());
    }

    @Test
    @DisplayName("Test WowoolException message and cause retention")
    void testWowoolException() {
        IllegalArgumentException cause = new IllegalArgumentException("Root cause");
        WowoolException ex = new WowoolException("Engine failure", cause);

        assertEquals("Engine failure", ex.getMessage());
        assertSame(cause, ex.getCause());
    }

    @Test
    @DisplayName("Verify standalone ~/.wowool default discovery")
    void testStandardWowoolDiscovery() {
        Path home = Path.of(System.getProperty("user.home"));
        Path expectedLib = home.resolve(".wowool/lib");
        Path expectedModels = home.resolve(".wowool/models");

        org.junit.jupiter.api.Assumptions.assumeTrue(
                java.nio.file.Files.isDirectory(expectedLib) && java.nio.file.Files.isDirectory(expectedModels),
                "Skipping ~/.wowool discovery test when ~/.wowool is not installed on this machine");

        Path dylibDir = com.wowool.sdk.internal.ffi.WowoolPaths.resolveDylibDir();
        Path wowoolRoot = com.wowool.sdk.internal.ffi.WowoolPaths.resolveWowoolRoot();

        assertEquals(expectedLib, dylibDir);
        assertEquals(expectedModels, wowoolRoot);
    }

    @Test
    @DisplayName("Test Annotation sealed hierarchy, pattern matching, and sentence-level annotations")
    void testAnnotationHierarchyAndPatternMatching() {
        TokenSpan t1 = new TokenSpan("Satya", "satya", "Prop", "satya", 0, 5, List.of("init-cap"));
        TokenSpan t2 = new TokenSpan("Nadella", "nadella", "Prop", "nadella", 6, 13, List.of("init-cap"));
        EntitySpan e1 = new EntitySpan("Person", "Satya Nadella", 0, 13, Map.of("canonical", "Satya Nadella"));

        SentenceSpan s1 = new SentenceSpan(0, 13, "Satya Nadella", List.of(t1, t2), List.of(e1));

        // Test Annotation interface contracts
        Annotation aToken = t1;
        Annotation aEntity = e1;
        Annotation aSentence = s1;

        assertTrue(aToken.isToken());
        assertFalse(aToken.isEntity());
        assertFalse(aToken.isSentence());
        assertEquals("Satya", t1.text());

        assertTrue(aEntity.isEntity());
        assertFalse(aEntity.isToken());
        assertEquals("Satya Nadella", e1.text());

        assertTrue(aSentence.isSentence());
        assertEquals(13, aSentence.length());

        // Spatial checks
        assertTrue(aSentence.contains(aToken));
        assertTrue(aSentence.contains(aEntity));
        assertTrue(aEntity.contains(aToken));
        assertTrue(aToken.overlaps(aEntity));
        assertTrue(aToken.containsOffset(2));
        assertFalse(aToken.containsOffset(5));

        // Sentence-level queries
        assertEquals(3, s1.annotations().size());
        assertTrue(s1.hasEntity("Person"));
        assertFalse(s1.hasEntity("City"));
        assertEquals(1, s1.entities("Person").size());
        assertEquals(2, s1.tokenCount());
        assertEquals(1, s1.entityCount());

        // Pattern matching in Java 22+
        int tokenCount = 0;
        int entityCount = 0;
        for (Annotation ann : s1.annotations()) {
            switch (ann) {
                case TokenSpan t -> tokenCount++;
                case EntitySpan e -> entityCount++;
                case SentenceSpan s -> {
                }
            }
        }
        assertEquals(2, tokenCount);
        assertEquals(1, entityCount);

        // Document-level annotations
        WowoolDocument doc = new WowoolDocument("Satya Nadella", "english", List.of(s1), List.of(e1), List.of(t1, t2),
                "{}");
        assertEquals(3, doc.annotations().size());
        assertEquals(1, doc.annotationsBetween(0, 5).size()); // only t1
        assertEquals(3, doc.annotationsBetween(0, 13).size()); // t1, t2, e1
    }
}

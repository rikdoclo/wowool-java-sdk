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

import com.wowool.sdk.internal.json.WowoolJsonParser;
import com.wowool.sdk.model.Annotation;
import com.wowool.sdk.model.EntitySpan;
import com.wowool.sdk.model.InternalConceptSpan;
import com.wowool.sdk.model.InternalTrace;
import com.wowool.sdk.model.Morpheme;
import com.wowool.sdk.model.ProfileReport;
import com.wowool.sdk.model.RuleProfileEntry;
import com.wowool.sdk.model.SentenceSpan;
import com.wowool.sdk.model.TokenSpan;
import com.wowool.sdk.model.WowoolDocument;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Comprehensive verification suite for all Wowool Java SDK 2.3.0 capabilities:
 * lossless recursive morphology &amp; compounds, dual UTF-16/UTF-8 offsets,
 * gapless token coverage, configurable analyzer/domain/document/compiler
 * options, internal Blackboard trace &amp; matching streams, native profiling,
 * domain cache release for hot-recompilation, provenance introspection, native
 * concept filtering, and declarative pipeline specification parsing.
 */
class Sdk23FeaturesTest {

    private static WowoolEngine engine;

    @BeforeAll
    static void setUp() {
        try {
            engine = WowoolEngine.create();
            try (WowoolPipeline probe = engine.pipeline("dutch")) {
                probe.analyze("test");
            }
        } catch (Throwable ignored) {
            engine = null;
        }
    }

    @AfterAll
    static void tearDown() {
        if (engine != null) {
            engine.close();
        }
    }

    @Test
    @DisplayName("Unit: lossless recursive Morpheme parsing, stem bugfix, sentence header attributes, and dual offsets")
    void testLosslessJsonParserAndDualOffsetsUnit() throws Exception {
        String text = "Café 🧪 omgevingsvergunning.";
        // UTF-8 byte map:
        // "Café" -> chars [0,4), bytes [0,5) ('é' = 2 bytes)
        // " " -> char [4,5), byte [5,6)
        // "🧪" -> chars [5,7) (surrogate pair = 2 UTF-16 chars), bytes [6,10) (4 UTF-8
        // bytes)
        // " " -> char [7,8), byte [10,11)
        // "omgevingsvergunning" -> chars [8,27), bytes [11,30)
        // "." -> chars [27,28), bytes [30,31)
        String rawJson = """
                {
                  "id": "unit-doc-01",
                  "language": "dutch",
                  "sentences": [
                    [1, 0, 31, [
                      [2, 0, 31, "Sentence", {"header": ["true"]}],
                      [3, 0, 5, "Café", ["init-cap"], [["café", "Nn-Sg", "loanword", "guesser"]]],
                      [3, 6, 10, "🧪", ["nf"], [["🧪", "Nn-Sym"]]],
                      [2, 11, 30, "Permit", {"rule_id": ["R_01"]}],
                      [3, 11, 30, "omgevingsvergunning", [], [
                        ["omgevingsvergunning", "Nn-Sg", "compound", [
                          ["omgeving", "Nn-Sg"],
                          ["vergunning", "Nn-Sg"]
                        ]],
                        ["omgevingsvergunning", "Prop-Std"]
                      ]],
                      [3, 30, 31, ".", [], [[".", "Punct-Sent"]]]
                    ]]
                  ]
                }
                """;

        WowoolDocument doc = WowoolJsonParser.parse(text, rawJson);
        assertEquals(Optional.of("unit-doc-01"), doc.id());
        assertTrue(doc.hasGaplessTokenCoverage(), "Token partition must cover text with whitespace-only gaps");

        SentenceSpan sent = doc.sentences().getFirst();
        assertTrue(sent.isHeader(), "Sentence header attribute must be preserved");
        assertEquals(0, sent.beginOffset());
        assertEquals(28, sent.endOffset());
        assertEquals(0, sent.beginByteOffset());
        assertEquals(31, sent.endByteOffset());

        byte[] utf8 = text.getBytes(StandardCharsets.UTF_8);
        for (Annotation ann : doc.annotations()) {
            String charSlice = text.substring(ann.beginOffset(), ann.endOffset());
            String byteSlice = new String(Arrays.copyOfRange(utf8, ann.beginByteOffset(), ann.endByteOffset()),
                    StandardCharsets.UTF_8);
            assertEquals(charSlice, byteSlice, "UTF-16 slice and UTF-8 byte slice must match identically");
        }

        TokenSpan cafe = doc.tokens().get(0);
        assertEquals("café", cafe.lemma());
        assertEquals("café", cafe.stem(), "stem() must reflect lemma/stem, not morphological property morph[2]");
        assertEquals(List.of("loanword", "guesser"), cafe.morphProperties());
        assertTrue(cafe.primaryMorpheme().orElseThrow().isGuessed());

        TokenSpan compound = doc.tokens().get(2);
        assertTrue(compound.isCompound());
        assertTrue(compound.isAmbiguous());
        assertEquals(2, compound.morphology().size());
        assertEquals(2, compound.components().size());
        assertEquals("omgeving", compound.components().get(0).lemma());
        assertEquals("vergunning", compound.components().get(1).lemma());
        assertEquals("vergunning", compound.primaryMorpheme().orElseThrow().head().lemma());
    }

    @Test
    @DisplayName("Unit: gapless token coverage rejects uncovered non-whitespace characters")
    void testGaplessCoverageDetectsUncoveredCharacters() {
        TokenSpan onlyFirst = new TokenSpan("Hallo", "hallo", "Intj", "hallo", 0, 5, List.of());
        WowoolDocument incomplete = new WowoolDocument("Hallo wereld", "dutch", List.of(), List.of(),
                List.of(onlyFirst), "{}");
        assertFalse(incomplete.hasGaplessTokenCoverage());

        WowoolDocument whitespaceTrailing = new WowoolDocument("Hallo   \n\t", "dutch", List.of(), List.of(),
                List.of(onlyFirst), "{}");
        assertTrue(whitespaceTrailing.hasGaplessTokenCoverage());
    }

    @Test
    @DisplayName("Unit: defensive map copies keep 2.3.0 records immutable after caller mutation")
    void testDefensiveMapImmutabilityOnRecords() {
        Map<String, Object> conceptAttrs = new LinkedHashMap<>();
        conceptAttrs.put("k", "v1");
        InternalConceptSpan concept = new InternalConceptSpan("City", "Brussel", 0, 7, 0, 7, conceptAttrs, false, false,
                false);
        conceptAttrs.put("k", "mutated");
        assertEquals(Optional.of("v1"), concept.firstAttribute("k"));

        Map<String, String> streams = new LinkedHashMap<>();
        streams.put("lemma", "brussel");
        InternalTrace trace = new InternalTrace(List.of(concept), streams);
        streams.put("lemma", "mutated");
        assertEquals(Optional.of("brussel"), trace.stream("lemma"));

        Map<String, Object> matches = new LinkedHashMap<>();
        matches.put("m", 1);
        Map<String, Integer> hits = new LinkedHashMap<>();
        hits.put("City", 1);
        RuleProfileEntry entry = new RuleProfileEntry("rules.wow", 1, 1, 100.0, hits);
        hits.put("City", 99);
        assertEquals(1, entry.totalHits());

        ProfileReport report = new ProfileReport(List.of(entry), matches);
        matches.put("m", 99);
        assertEquals(1, report.overlappingMatches().get("m"));

        Map<String, Object> sentAttrs = new LinkedHashMap<>();
        sentAttrs.put("header", "true");
        SentenceSpan sentence = new SentenceSpan(0, 5, 0, 5, "Hallo", List.of(), List.of(), sentAttrs);
        sentAttrs.put("header", "false");
        assertTrue(sentence.isHeader());
    }

    @Test
    @DisplayName("Live FFM (NL & EN): dual UTF-16/UTF-8 offsets with multi-byte accents, currency, and 4-byte emoji")
    void testLiveDualOffsetsAndGaplessCoverageNlAndEn() {
        Assumptions.assumeTrue(engine != null, "Requires licensed native Wowool engine");

        String nlText = "Café 🧪 tweeëntwintig €50 in Brussel.";
        try (WowoolPipeline nlPipe = engine.pipeline("dutch", "entity")) {
            WowoolDocument nlDoc = nlPipe.analyze(nlText);
            verifyDualOffsetInvariants(nlText, nlDoc);
            assertTrue(nlDoc.hasEntity("City"));
        }

        String enText = "Café 🧪 twenty-two €50 in London.";
        try (WowoolPipeline enPipe = engine.pipeline("english", "entity")) {
            WowoolDocument enDoc = enPipe.analyze(enText);
            verifyDualOffsetInvariants(enText, enDoc);
            assertTrue(enDoc.hasEntity("City"));
        }
    }

    private static void verifyDualOffsetInvariants(String text, WowoolDocument doc) {
        assertTrue(doc.hasGaplessTokenCoverage(), "Live tokenizer output must satisfy gapless whitespace coverage");
        byte[] utf8 = text.getBytes(StandardCharsets.UTF_8);
        assertEquals(utf8.length, doc.sentences().getLast().endByteOffset());

        for (SentenceSpan s : doc.sentences()) {
            String fromChars = text.substring(s.beginOffset(), s.endOffset());
            String fromBytes = new String(Arrays.copyOfRange(utf8, s.beginByteOffset(), s.endByteOffset()),
                    StandardCharsets.UTF_8);
            assertEquals(s.text(), fromChars);
            assertEquals(fromChars, fromBytes);
        }
        for (Annotation ann : doc.annotations()) {
            String fromChars = text.substring(ann.beginOffset(), ann.endOffset());
            String fromBytes = new String(Arrays.copyOfRange(utf8, ann.beginByteOffset(), ann.endByteOffset()),
                    StandardCharsets.UTF_8);
            assertEquals(fromChars, fromBytes);
        }
    }

    @Test
    @DisplayName("Live FFM (NL): recursive 3-part compound decomposition tree on 'omgevingsvergunningsaanvraag'")
    void testLiveDutchCompoundDecomposition() {
        Assumptions.assumeTrue(engine != null, "Requires licensed native Wowool engine");

        try (WowoolPipeline nlPipe = engine.pipeline("dutch")) {
            WowoolDocument doc = nlPipe.analyze("De omgevingsvergunningsaanvraag van Jansens werd goedgekeurd.");
            TokenSpan compound = doc.tokens().stream()
                    .filter(t -> "omgevingsvergunningsaanvraag".equalsIgnoreCase(t.literal())).findFirst()
                    .orElseThrow();

            assertTrue(compound.isCompound(), "Expected Dutch compound token");
            assertEquals("omgevingsvergunningsaanvraag", compound.stem());
            assertTrue(compound.morphProperties().contains("compound"));
            assertEquals(3, compound.components().size());
            assertEquals(List.of("omgeving", "vergunning", "aanvraag"),
                    compound.components().stream().map(Morpheme::lemma).toList());
            assertEquals("aanvraag", compound.primaryMorpheme().orElseThrow().head().lemma());
        }
    }

    @Test
    @DisplayName("Live FFM (NL & EN): AnalyzerOptions.allReadings() retains full morphological reading sets")
    void testLiveAllReadingsVsDefaultDisambiguation() {
        Assumptions.assumeTrue(engine != null, "Requires licensed native Wowool engine");

        String nlSentence = "Het bedrijf werkt goed.";
        try (WowoolPipeline defaultPipe = engine.pipeline("dutch");
                WowoolPipeline allReadingsPipe = engine.pipeline("dutch", AnalyzerOptions.allReadings())) {
            WowoolDocument disambiguated = defaultPipe.analyze(nlSentence);
            WowoolDocument allReadings = allReadingsPipe.analyze(nlSentence);

            TokenSpan bedrijfDisamb = disambiguated.tokens().get(1);
            TokenSpan bedrijfAll = allReadings.tokens().get(1);
            assertEquals(1, bedrijfDisamb.morphology().size());
            assertTrue(bedrijfAll.isAmbiguous(), "Expected multiple readings for 'bedrijf' when HMM/POS disabled");
            assertTrue(allReadings.hasLemma("bedrijf"));
            assertTrue(allReadings.hasLemma("bedrijven"));
        }

        String enSentence = "The company can record a fine.";
        try (WowoolPipeline enDefault = engine.pipeline("english");
                WowoolPipeline enAll = engine.pipeline("english", AnalyzerOptions.allReadings())) {
            int defaultTotalReadings = enDefault.analyze(enSentence).tokens().stream()
                    .mapToInt(t -> t.morphology().size()).sum();
            int allTotalReadings = enAll.analyze(enSentence).tokens().stream().mapToInt(t -> t.morphology().size())
                    .sum();
            assertTrue(allTotalReadings > defaultTotalReadings,
                    "All-readings mode in English must preserve strictly more readings than HMM-disambiguated mode");
        }
    }

    @Test
    @DisplayName("Live FFM (NL & EN): DocumentOptions with id, ISO-8601 documentDate, dates domain, and live Sentence header")
    void testLiveDocumentDateAndTemporalDomains() {
        Assumptions.assumeTrue(engine != null, "Requires licensed native Wowool engine");

        DocumentOptions nlOpts = DocumentOptions.withIsoDate("2025-05-15");
        DocumentOptions fullNlOpts = DocumentOptions.builder().id("temporal-nl-42")
                .documentDate(nlOpts.documentDate().orElseThrow()).dateOrder(nlOpts.dateOrder().orElseThrow())
                .documentDateFormat(nlOpts.documentDateFormat().orElseThrow()).captureMetadata(true).build();

        try (WowoolPipeline nlDatesPipe = engine.pipeline("dutch", "entity", "dates")) {
            WowoolDocument nlDoc = nlDatesPipe.analyze("De aanvraag werd 2 dagen geleden ingediend op 10/05/2025.",
                    fullNlOpts);
            assertEquals(Optional.of("temporal-nl-42"), nlDoc.id());
            assertTrue(nlDoc.hasEntity("Date"), "Expected absolute Date entity");
            assertTrue(nlDoc.hasEntity("TimePhrase"), "Expected relative TimePhrase entity");
        }

        try (WowoolPipeline enDatesPipe = engine.pipeline("english", "dates")) {
            DocumentOptions enOpts = DocumentOptions.builder().id("temporal-en-07").documentDate("2020-01-10")
                    .dateOrder("YMD").documentDateFormat("%Y-%m-%d").build();
            WowoolDocument enDoc = enDatesPipe.analyze("Published on 10/Jan/2020. John went to London 2 days ago.",
                    enOpts);

            assertEquals(Optional.of("temporal-en-07"), enDoc.id());
            assertEquals(2, enDoc.sentenceCount());
            assertTrue(enDoc.sentences().getFirst().isHeader(),
                    "First sentence 'Published on 10/Jan/2020.' must carry live header=true sentence attribute");

            List<EntitySpan> relPhrases = enDoc.entities("TimePhrase").stream()
                    .filter(e -> Optional.of("relative").equals(e.firstAttribute("type"))).toList();
            assertFalse(relPhrases.isEmpty(), "Expected relative TimePhrase ('2 days ago') with type=relative");
            assertEquals("2 days ago", relPhrases.getFirst().literal());
        }
    }

    @Test
    @DisplayName("Live FFM: InternalTrace captures non-destructive wow::filter deletions and all 6 matching streams")
    void testLiveInternalBlackboardTraceAndStreams() {
        Assumptions.assumeTrue(engine != null, "Requires licensed native Wowool engine");

        try (WowoolPipeline pipe = engine.pipeline("dutch", "entity")) {
            String text = "Mark Van Den Berg werkte bij Omega Pharma in Brussel.";
            WowoolDocument doc = pipe.analyze(text, DocumentOptions.builder().captureInternalTrace(true).build());

            assertTrue(doc.internalJson().isPresent());
            InternalTrace trace = doc.internalTrace().orElseThrow();

            // Verify all 6 native matching streams are exported
            Set<String> expectedStreams = Set.of("literal", "lemma", "normalized_literal", "normalized_lemma",
                    "component", "head");
            assertTrue(trace.streams().keySet().containsAll(expectedStreams),
                    "Expected all 6 native streams, got: " + trace.streams().keySet());

            // "Berg" is matched as City/GivenName internally and suppressed by wow::filter
            // in dutch-entity
            assertFalse(trace.filteredConcepts().isEmpty(),
                    "Internal trace must expose concepts suppressed by wow::filter");
            assertTrue(trace.concepts().stream().anyMatch(InternalConceptSpan::isFilterOperator),
                    "Internal trace must include wow::filter operator markers");
            assertTrue(trace.concepts("VP").stream().anyMatch(c -> c.firstAttribute("negation").isPresent()),
                    "Internal trace must expose internal syntactic VP scope with negation attribute");
        }
    }

    @Test
    @DisplayName("Live FFM: ProfileReport captures native per-rule and per-lexicon nanosecond timings")
    void testLiveNativeProfilingReport() {
        Assumptions.assumeTrue(engine != null, "Requires licensed native Wowool engine");

        try (WowoolPipeline pipe = engine.pipeline("dutch", AnalyzerOptions.withProfiler(), "entity")) {
            WowoolDocument doc = pipe.analyze("Mark Van Den Berg werkte bij Omega Pharma in Brussel.",
                    DocumentOptions.builder().captureProfiling(true).build());

            assertTrue(doc.profilingJson().isPresent());
            ProfileReport report = doc.profileReport().orElseThrow();
            assertFalse(report.entries().isEmpty());
            assertTrue(report.totalTriggeredRules() > 0, "Expected positive triggered rule count");
            assertTrue(report.totalLexiconNanos() > 0.0, "Expected positive lexicon lookup timing");
            assertFalse(report.activeEntries().isEmpty());
        }
    }

    @Test
    @DisplayName("Live FFM: validateSource(parse_only) and releaseDomain() hot-recompilation at same .dom path")
    void testLiveValidateSourceAndHotRecompileReleaseDomain() throws Exception {
        Assumptions.assumeTrue(engine != null, "Requires licensed native Wowool engine");

        DomainCompiler compiler = engine.compiler();

        // 1. In-memory parse_only validation without disk I/O
        CompilationResult validRes = compiler.validateSource("rule: { 'alfa' } = AlphaConcept;", "dutch");
        assertTrue(validRes.success(), "Valid syntax should pass validateSource: " + validRes.diagnostics());
        assertNull(validRes.outputFile(), "validateSource must not report a disk output file");

        CompilationResult invalidRes = compiler.validateSource("rule { 'missing_colon' } = BadConcept;", "dutch");
        assertFalse(invalidRes.success(), "Invalid syntax must fail validateSource");
        assertFalse(invalidRes.diagnostics().isEmpty());

        // 2. Hot-recompilation at the exact same .dom path using
        // engine.releaseDomain(path)
        Path hotDom = Files.createTempFile("sdk23_hot_reload_", ".dom");
        try {
            assertTrue(compiler.compileSource("rule: { 'signaal' } = SignalV1;", hotDom, "dutch").success());
            try (WowoolPipeline p1 = engine.pipeline("dutch", hotDom.toString())) {
                WowoolDocument d1 = p1.analyze("Een duidelijk signaal.");
                assertTrue(d1.hasEntity("SignalV1"));
                assertFalse(d1.hasEntity("SignalV2"));
            }

            // Recompile in-place with SignalV2 and evict stale cached FST from Engine
            // DomainStore
            assertTrue(compiler.compileSource("rule: { 'signaal' } = SignalV2;", hotDom, "dutch").success());
            engine.releaseDomain(hotDom);

            try (WowoolPipeline p2 = engine.pipeline("dutch", hotDom.toString())) {
                WowoolDocument d2 = p2.analyze("Een duidelijk signaal.");
                assertFalse(d2.hasEntity("SignalV1"), "Stale SignalV1 must be evicted after releaseDomain");
                assertTrue(d2.hasEntity("SignalV2"), "Freshly compiled SignalV2 must fire after releaseDomain");
            }

            engine.purgeDomains();
            assertThrows(IllegalArgumentException.class, () -> engine.purgeDomains(-1, null));
            assertThrows(IllegalArgumentException.class, () -> engine.purgeDomains(null, -1));
        } finally {
            Files.deleteIfExists(hotDom);
            Files.deleteIfExists(Path.of(hotDom.toString() + "_inc"));
        }
    }

    @Test
    @DisplayName("Live FFM: provenance introspection (resolvedAnalyzerFile, resolvedDomainFile, domainConcepts) & P2 Filter/Spec")
    void testLiveProvenanceFilterAndPipelineSpec() {
        Assumptions.assumeTrue(engine != null, "Requires licensed native Wowool engine");

        assertTrue(engine.nativeEngineInfo().contains("sdk_version"));

        WowoolPipelineSpec spec = WowoolPipelineSpec.parse("dutch(disambiguate=false,hmm=false),entity");
        assertEquals("dutch", spec.language());
        assertFalse(spec.analyzerOptions().disambiguate());
        assertFalse(spec.analyzerOptions().hmm());
        assertEquals(List.of("entity"), spec.domains());

        try (WowoolFilter personOnlyFilter = engine.filter("Person");
                WowoolPipeline pipe = engine.pipelineFromSpec("dutch(disambiguate=false,hmm=false),entity")) {
            Path analyzerFile = pipe.resolvedAnalyzerFile();
            Path domainFile = pipe.resolvedDomainFile(0);
            assertTrue(Files.isRegularFile(analyzerFile), "Resolved analyzer file must exist: " + analyzerFile);
            assertTrue(analyzerFile.getFileName().toString().endsWith(".language"));
            assertTrue(Files.isRegularFile(domainFile), "Resolved domain file must exist: " + domainFile);
            assertTrue(domainFile.getFileName().toString().endsWith(".dom"));

            List<String> concepts = engine.domainConcepts(domainFile);
            assertTrue(concepts.containsAll(List.of("Person", "City", "Company")),
                    "domainConcepts must list entity concepts, got: " + concepts);

            assertTrue(personOnlyFilter.info().contains("Person"));

            String sample = "Mark Van Den Berg werkte bij Omega Pharma in Brussel.";
            WowoolDocument filteredDoc = pipe.analyze(sample, DocumentOptions.defaults(), personOnlyFilter);
            assertTrue(filteredDoc.hasEntity("Person"), "Allowed concept Person must remain");
            assertFalse(filteredDoc.hasEntity("City"), "Unlisted concept City must be pruned by native WowoolFilter");
            assertFalse(filteredDoc.hasEntity("Company"),
                    "Unlisted concept Company must be pruned by native WowoolFilter");

            WowoolFilter closedFilter = engine.filter("Person");
            closedFilter.close();
            assertThrows(IllegalStateException.class, closedFilter::info);
            assertThrows(IllegalStateException.class,
                    () -> pipe.analyze(sample, DocumentOptions.defaults(), closedFilter));
        }
    }
}

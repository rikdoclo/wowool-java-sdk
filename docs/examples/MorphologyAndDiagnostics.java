import com.wowool.sdk.AnalyzerOptions;
import com.wowool.sdk.DocumentOptions;
import com.wowool.sdk.WowoolEngine;
import com.wowool.sdk.WowoolPipelineSpec;
import com.wowool.sdk.model.Morpheme;
import com.wowool.sdk.model.TokenSpan;

import java.util.List;

/**
 * Exercise 2.3.0 morphology, dual offsets, diagnostics, native filtering and
 * pipeline spec parsing.
 */
public class MorphologyAndDiagnostics {
    public static void main(String[] args) {
        try (var engine = WowoolEngine.create()) {
            // 1. Recursive compound decomposition, dual offsets, and gapless coverage
            try (var pipe = engine.pipeline("dutch")) {
                var doc = pipe.analyze("De omgevingsvergunningsaanvraag werd goedgekeurd.");
                TokenSpan compound = doc.tokens().stream()
                        .filter(t -> "omgevingsvergunningsaanvraag".equalsIgnoreCase(t.literal())).findFirst()
                        .orElseThrow();
                var parts = compound.components().stream().map(Morpheme::lemma).toList();
                var head = compound.primaryMorpheme().orElseThrow().head().lemma();
                if (!doc.hasGaplessTokenCoverage() || !compound.isCompound()
                        || !parts.equals(List.of("omgeving", "vergunning", "aanvraag")) || !"aanvraag".equals(head)) {
                    throw new IllegalStateException("Unexpected compound decomposition: " + parts);
                }
                System.out.println("Compound " + compound.literal() + " -> " + parts + " (head=" + head + ", bytes="
                        + compound.beginByteOffset() + ".." + compound.endByteOffset() + ")");
            }

            // 2. All morphological readings without POS/HMM disambiguation
            try (var pipe = engine.pipeline("dutch", AnalyzerOptions.allReadings())) {
                var doc = pipe.analyze("Het bedrijf werkt goed.");
                var token = doc.tokens().get(1);
                if (!token.isAmbiguous() || !doc.hasLemma("bedrijf") || !doc.hasLemma("bedrijven")) {
                    throw new IllegalStateException("Expected ambiguous readings for 'bedrijf'");
                }
                System.out.println("AllReadings " + token.literal() + " -> " + token.morphology().size() + " readings");
            }

            // 3. Temporal anchor, internal Blackboard trace, and native profiling
            var spec = WowoolPipelineSpec.parse("dutch(profiler=true),entity");
            var opts = DocumentOptions.builder().id("example-doc-23").documentDate("2025-05-15").dateOrder("YMD")
                    .documentDateFormat("%Y-%m-%d").captureInternalTrace(true).captureProfiling(true).build();
            try (var filter = engine.filter("Person"); var pipe = engine.createPipeline(spec)) {
                var sample = "Mark Van Den Berg werkte bij Omega Pharma in Brussel.";
                var doc = pipe.analyze(sample, opts);
                var trace = doc.internalTrace().orElseThrow();
                var profile = doc.profileReport().orElseThrow();
                if (doc.id().isEmpty() || trace.filteredConcepts().isEmpty() || profile.totalTriggeredRules() <= 0) {
                    throw new IllegalStateException("Missing expected 2.3.0 diagnostic buffers");
                }
                System.out.println("Diagnostics id=" + doc.id().get() + ", streams=" + trace.streams().size()
                        + ", filtered=" + trace.filteredConcepts().size() + ", rules=" + profile.totalTriggeredRules());

                // 4. Native post-analysis concept filter
                var filtered = pipe.analyze(sample, DocumentOptions.defaults(), filter);
                if (!filtered.hasEntity("Person") || filtered.hasEntity("City") || filtered.hasEntity("Company")) {
                    throw new IllegalStateException("Expected native filter to retain only Person");
                }
                System.out.println("Filtered entities=" + filtered.entityCount() + " (Person only)");
            }
        }
    }
}

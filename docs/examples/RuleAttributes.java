import com.wowool.sdk.WowoolEngine;
import com.wowool.sdk.rule.WowoolRule;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** Compile a Dutch rule and verify its attributes on synthetic text. */
public class RuleAttributes {
    public static void main(String[] args) throws Exception {
        var rule = WowoolRule.unnamed().matching("werkt", "bij")
                .yields("Work", Map.of("source", "test", "code", "A1"));
        Path dir = Files.createTempDirectory(Files.createDirectories(Path.of("target")), "rules-");
        try (var engine = WowoolEngine.create()) {
            var result = engine.compiler().compileRule(rule, dir.resolve("work.dom").toAbsolutePath(), "dutch");
            if (!result.success()) {
                throw new IllegalStateException("Compilation failed " + result.diagnostics());
            }
            try (var pipeline = engine.pipeline("dutch", result.outputFile().toString())) {
                var hit = pipeline.analyze("Jan werkt bij de gemeente.").findFirst("Work").orElseThrow();
                if (!"test".equals(hit.firstAttribute("source").orElseThrow())
                        || !"A1".equals(hit.firstAttribute("code").orElseThrow())
                        || pipeline.analyze("Jan woont bij de beek.").hasEntity("Work")) {
                    throw new IllegalStateException("Unexpected rule result");
                }
                System.out.println(hit.literal() + " " + hit.attributes());
            }
        }
    }
}

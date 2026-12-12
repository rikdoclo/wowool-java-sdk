import com.wowool.sdk.PipelineTimeoutException;
import com.wowool.sdk.WowoolEngine;

import java.time.Duration;
import java.util.List;

/** Exercise saturation and recovery with a single Dutch pipeline. */
public class PoolLimits {
    public static void main(String[] args) {
        try (var engine = WowoolEngine.create(); var pool = engine.pool("dutch", 1)) {
            var held = pool.acquire();
            try {
                pool.analyze("Test.", Duration.ZERO);
                throw new IllegalStateException("Expected a busy pool");
            } catch (PipelineTimeoutException expected) {
                System.out.println("Busy " + pool.metrics());
            } finally {
                pool.release(held);
            }

            var text = "Jan werkt bij de gemeente.";
            var doc = pool.withPipeline(Duration.ofMillis(100), pipeline -> pipeline.analyze(text));
            var inputs = List.of(text, "De trein vertrekt.");
            var batch = pool.analyzeBatch(inputs);
            if (!doc.text().equals(text) || !batch.stream().map(d -> d.text()).toList().equals(inputs)
                    || pool.metrics().timeouts() != 1 || pool.availableCount() != 1) {
                throw new IllegalStateException("Unexpected result after recovery");
            }
            System.out.println("Ready " + pool.metrics());
        }
    }
}

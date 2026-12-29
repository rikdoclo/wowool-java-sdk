# SDK upgrades and rollback

| SDK | Source tag | Previous release | What to check |
| --- | --- | --- | --- |
| 2.3.0 | [v2.3.0](https://github.com/rikdoclo/wowool-java-sdk/tree/v2.3.0) | v2.2.0 | Morphology/stem migration, dual offsets, diagnostics, filter and hot-reload |
| 2.2.0 | [v2.2.0](https://github.com/rikdoclo/wowool-java-sdk/tree/v2.2.0) | v2.1.1 | Pool saturation, timeout handling, batch order and shutdown |
| 2.1.1 | [v2.1.1](https://github.com/rikdoclo/wowool-java-sdk/tree/v2.1.1) | v2.1.0 | Attribute output, config logs and pool ownership |

The [changelog](../CHANGELOG.md) covers the full difference between tags. The development baseline immediately before 2.1.1 was [7ce4a18](https://github.com/rikdoclo/wowool-java-sdk/commit/7ce4a18738e55794e881220aa30b81d43a866b44). It includes installer fixes absent from v2.1.0 and uses the same Maven version as v2.1.0. Keep those builds separate.

## Verify a source release

A Git tag identifies the source. Maven publication is separate. Use a fresh checkout, Maven and JDK 22 or later. Run native checks with a configured license, engine and Dutch model including the entity domain. Keep credentials outside the checkout.

```sh
tag=v2.3.0
git clone --branch "$tag" --depth 1 git@github.com:rikdoclo/wowool-java-sdk.git "sdk-$tag"
cd "sdk-$tag"
git rev-parse HEAD
./scripts/local-verify.sh --full
./mvnw -DskipTests install
```

Pin `com.wowool:wowool-sdk-java` to the tag's numeric version in your application. Record the resolved artifact checksum, source commit, JDK, engine, models and custom domains. Some SDK tests permit missing native assets. Verify the native rule and pool tests ran and inspect benchmark output before promotion.

## Run the examples

From the checkout after packaging, copy runtime dependencies and run the Java source files. On Windows, use a semicolon as the classpath separator. The rule example writes a fresh domain under `target/` and checks two attributes on one match and zero matches on the control sentence.

```sh
./mvnw dependency:copy-dependencies -DincludeScope=runtime
java --enable-native-access=ALL-UNNAMED -Dwowool.auto.install=false -cp "target/wowool-sdk-java-2.3.0.jar:target/dependency/*" docs/examples/RuleAttributes.java
java --enable-native-access=ALL-UNNAMED -Dwowool.auto.install=false -cp "target/wowool-sdk-java-2.3.0.jar:target/dependency/*" docs/examples/PoolLimits.java
java --enable-native-access=ALL-UNNAMED -Dwowool.auto.install=false -cp "target/wowool-sdk-java-2.3.0.jar:target/dependency/*" docs/examples/MorphologyAndDiagnostics.java
```

The pool example prints a busy snapshot with one timeout and a ready snapshot with one free slot. The morphology example verifies compound decomposition, all-readings mode, internal Blackboard traces, native profiling, and concept filtering. For 2.1.1, follow the instructions in [that tag's guide](https://github.com/rikdoclo/wowool-java-sdk/blob/v2.1.1/docs/RELEASES.md). Only the rule example is available there.

## Source release checklist

1. Match the POM version, README, developer guide, examples and dated changelog entry. Run the full harness and examples from the release tree.
2. Push the release commit and its annotated tag atomically over SSH. Check that the remote tag resolves to the tested commit and GitHub CI succeeds.
3. Publish a GitHub Release against the existing tag. Include compatibility notes, the comparison link and a link to this guide at the tag. Confirm that the Releases page shows the intended latest stable release.

## Restore a deployment

To reverse a 2.3.0 rollout, redeploy the application previously built against 2.2.0. Swapping the JAR alone can cause linkage or behavior mismatches in code that calls the new 2.3.0 APIs, deconstructs the updated records (`TokenSpan`, `EntitySpan`, `SentenceSpan`, `WowoolDocument`), or relies on the fixed `TokenSpan.stem()` / `morphProperties()` split.

1. Retain the last working application artifact, configuration, native engine, models and compiled domains together. Test the candidate on synthetic inputs before switching traffic.
2. On regression, stop new work and drain outstanding requests. Redeploy that complete previous set. If rebuilding, select the previous tag in a fresh directory, pin its numeric dependency version and rebuild the application from the matching revision. Restart the process.
3. Check startup, a positive and a negative rule match, and pool availability after a failed request. Compare against the previous release's expected output.
4. Rolling back to 2.1.0 restores its known limitations. Avoid logging config objects, use trusted preinstalled assets, and use explicit DSL for attributes. Prefer a forward fix when possible.

For a source regression, revert the affected change on a new branch, choose a new patch version, update the changelog and repeat verification. Keep published tags immutable. Never move a tag to a different commit.

# Changelog

All notable changes to the **Wowool Java SDK** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

---

## [2.3.0] - 2026-12-29

[Compare v2.2.0 with v2.3.0](https://github.com/rikdoclo/wowool-java-sdk/compare/v2.2.0...v2.3.0) · [Upgrade and rollback](docs/RELEASES.md)

### Added

- Lossless recursive morphology (`Morpheme`) and compound decomposition trees on `TokenSpan` (`morphology()`, `primaryMorpheme()`, `morphProperties()`, `components()`, `isCompound()`, `isAmbiguous()`).
- Dual UTF-16 character and UTF-8 byte offsets (`beginByteOffset()`, `endByteOffset()`, `byteLength()`) on `Annotation`, `TokenSpan`, `EntitySpan`, and `SentenceSpan`, plus `WowoolDocument.hasGaplessTokenCoverage()`.
- Sentence-level attributes (`attributes()`, `firstAttribute(String)`, `isHeader()`) on `SentenceSpan`.
- Immutable options records and builders: `AnalyzerOptions`, `DomainOptions`, `DocumentOptions`, and `CompilerOptions`, wired through `WowoolEngine`, `WowoolPipeline`, `WowoolPipelinePool`, and `DomainCompiler`.
- In-memory rule validation (`DomainCompiler.validateSource(String, String)`) without disk output.
- Internal Blackboard trace (`InternalTrace`, `InternalConceptSpan`, `doc.internalTrace()`, `doc.internalJson()`, `doc.metadataJson()`) exposing deleted/filtered concepts and all six native matching streams.
- Native C++ rule and lexicon profiling (`ProfileReport`, `RuleProfileEntry`, `doc.profileReport()`, `doc.profilingJson()`).
- Domain cache eviction and provenance introspection: `WowoolEngine.releaseDomain(...)`, `purgeDomains(...)`, `domainConcepts(Path)`, `nativeEngineInfo()`, `WowoolPipeline.resolvedAnalyzerFile()`, `resolvedDomainFile(int)`, `analyzerOptions()`, and `domainOptions()`.
- Native post-analysis concept filtering (`WowoolFilter`, `engine.filter(...)`) and declarative pipeline specification parsing (`WowoolPipelineSpec.parse(...)`, `engine.createPipeline(WowoolPipelineSpec)`, `engine.pipelineFromSpec(String)`).
- Executable Java example [MorphologyAndDiagnostics.java](docs/examples/MorphologyAndDiagnostics.java).

### Changed

- `WowoolDocument.tokensByLemma`, `hasLemma`, `tokensByPos`, and `hasPos` now match across all retained morphological readings in `TokenSpan.morphology()`.
- Native string marshaling in `WowoolNative` explicitly enforces `StandardCharsets.UTF_8`.
- `WowoolPipeline.create` uses a confined `Arena` for transient initialization buffers instead of retaining them in the engine's shared arena.
- New immutable model records (`InternalConceptSpan`, `InternalTrace`, `ProfileReport`, `RuleProfileEntry`, `SentenceSpan`) defensively copy incoming maps.
- `WowoolEngine.purgeDomains(Integer, Integer)` rejects negative retention limits with `IllegalArgumentException`.

### Fixed

- Fixed `TokenSpan.stem()` previously reading morphological property tags (`morph[2]`) instead of the stem/lemma; morphological property tags are now exposed via `TokenSpan.morphProperties()` and `Morpheme.properties()`.
- Intermediate native result handles are now decremented when a domain or filter stage returns a new native pointer.
- Serialized `WowoolFilter` operations and `close()` with a lock to prevent concurrent use-after-free.

### Upgrade notes

- Backwards-compatible constructors preserve existing 2.2.0 signatures on `TokenSpan`, `EntitySpan`, `SentenceSpan`, and `WowoolDocument`.
- Callers using canonical record constructors or Java record deconstruction patterns on those records must account for the added components.
- Callers relying on `TokenSpan.stem()` returning property strings such as `"compound"` or `"guesser"` should migrate to `TokenSpan.morphProperties()`.
- Applications adopting new 2.3.0 classes or methods require their matching previous application build when reverting to `2.2.0`.

---

## [2.2.0] - 2026-12-13

[Compare v2.1.1 with v2.2.0](https://github.com/rikdoclo/wowool-java-sdk/compare/v2.1.1...v2.2.0) · [Upgrade and rollback](docs/RELEASES.md)

### Added

- `WowoolPipelinePool.analyze(String, Duration)` and `withPipeline(Duration, Function)` let callers limit how long they wait for a pipeline. The timeout ends at acquisition.
- `PipelineTimeoutException` identifies acquisition timeouts, including those from `acquire(Duration)`. Existing `WowoolException` handlers still catch it.
- `pool.metrics()` reports capacity, idle and borrowed pipelines, waiting callers, acquisition timeouts and shutdown state. See the [executable Java example](docs/examples/PoolLimits.java).

### Changed

- Each `analyzeBatch` call now schedules at most one worker per pool slot. Results remain unmodifiable and in input order. The batch still stores all input references and results.
- Timed acquisition includes lock contention and preserves interrupt status.

### Fixed

- A pipeline serializes native analysis, domain inspection and close operations with the same lock.
- The final native result is released even when copying its JSON buffer fails.

### Upgrade notes

Existing method signatures remain available. For incremental work use [the stream overload](docs/DEVELOPER_GUIDE.md#choosing-an-analysis-method). Applications that use the new methods or exception type need their matching previous application build when reverting to 2.1.1.

---

## [2.1.1] - 2026-12-13

[Compare v2.1.0 with v2.1.1](https://github.com/rikdoclo/wowool-java-sdk/compare/v2.1.0...v2.1.1) · [Upgrade and rollback](docs/RELEASES.md)

### Security

- `WowoolConfig.toString()` redacts the license key. The explicit accessor still returns it. Check existing logs for exposure and rotate any exposed key.
- Includes the installer archive path checks merged in #19, #20 and #21 since v2.1.0.

### Fixed

- `WowoolRule` copies yield attributes. Mutating the input map can no longer change a rule's hash or generated source.
- `toDsl()`, `compileRule` and rule sets now include string attributes in deterministic order. Rules without attributes keep their previous syntax.
- `WowoolPipelinePool.release` rejects foreign and already idle instances. Closing a pool wakes waiting callers and defers disposal of active pipelines until return.
- Includes earlier fixes for Windows library discovery and Linux AArch64 support from #15.

### Changed

- Includes the Jackson Databind 2.23.0, ArchUnit 1.5.1 and Spotless 3.12.0 updates and Maven CI retry changes merged since v2.1.0.

### Upgrade notes

Review previously ignored [yield attributes](docs/DEVELOPER_GUIDE.md#yield-attributes) before recompiling. Invalid values can now fail serialization. Treat generated rule text as sensitive if it contains private data. Follow the [pool ownership contract](docs/DEVELOPER_GUIDE.md#pool-ownership-and-shutdown) when shutting down services.

---

## [2.1.0] - 2026-10-20

### Overview

Wowool Java SDK v2.1.0 is a feature and reliability release introducing zero-configuration on-demand native engine and language model provisioning, enterprise Kubernetes (K8s) OCI container image pre-baking tooling, deterministic model version pinning, granular model lifecycle management, and live model introspection APIs.

This release completely removes the need for Python, pip, or virtual environment workarounds to acquire native binaries and models. All distribution packages are streamed directly as standard ZIP archives over HTTPS via pure Java standard libraries (`java.net.http` and `java.util.zip`).

---

### Added

#### 1. Zero-Configuration Native Engine Provisioning (`com.wowool.sdk.installer`)
- **Automated First-Run Bootstrapping (`WowoolInstaller.installIfNeeded`):** When `WowoolEngine.create()` runs and the local engine directory (`~/.wowool`) is absent, the SDK automatically downloads and unpacks the appropriate platform binaries (`libwowool.*`) and default language models directly into `~/.wowool`.
- **Pure Java Implementation:** 100% standard Java 22+ utilizing `java.net.http.HttpClient` and streaming `java.util.zip.ZipInputStream`. No Python, pip, virtual environments, or build tools are required.
- **JPMS Module Export:** Added `requires java.net.http` and `exports com.wowool.sdk.installer` to `module-info.java`.

#### 2. Production Kubernetes & Enterprise OCI Container Pre-Baking
- **Deterministic Container Builds (`scripts/install-wowool.sh` & CLI):** Standalone shell script and Java CLI entry point (`WowoolInstaller.main`) allowing Dockerfile builds to pre-bake Linux native binaries and models into `/opt/wowool` in a single command.
- **Offline Immutable Pod Deployments:** Kubernetes pods run fully self-contained and offline with sub-millisecond cold starts, eliminating runtime network egress and volume attachment overhead.

#### 3. Deterministic Model Version Pinning (`dutch@3.2.8`)
- **Explicit Version Syntax (`PackageSpec`):** Both Java APIs and CLI tools support exact version pinning (e.g. `dutch@3.2.8` or `wowool-dutch==3.2.8`) to guarantee reproducibility and prevent model drift in production environments.
- Defaults to the latest stable release on PyPI when a version tag is omitted.

#### 4. Granular Model Lifecycle & Updates
- **Model-Only Updates (`WowoolInstaller.installModels`):** Update linguistic domain models (`~8 MB`) without downloading or modifying the heavy C++ native library bundle (`~80 MB`) using the `--models-only` flag.
- **Runtime On-Demand Language Provisioning:** Calling `engine.pipeline("english", ...)` dynamically detects missing language assets in `wowoolRoot`, retrieves the required language package on the fly, and initializes the pipeline without restarting the application.

#### 5. Linguistic Model & Domain Introspection API (`com.wowool.sdk.WowoolEngine`)
- **`engine.availableLanguages()`:** Discovers all installed language models in `wowoolRoot` with formatted versions (e.g., `["dutch (v3.2.8)"]`).
- **`engine.availableDomains(language)`:** Discovers all available binary `.dom` domains for a given language (e.g., `["entity (v3.2.8)", "anonymizer (v3.2.8)"]`).
- **Path Discovery Helpers:** Added `WowoolPaths.listAvailableLanguages(Path)` and `WowoolPaths.listAvailableDomains(Path, String)`.

---

### Fixed & Hardened

- **CI / Spotless Build Stability:** Pinned Spotless Eclipse JDT formatter to version `4.34` with an explicit fallback P2 mirror (`ftp.osuosl.org`), permanently eliminating transient `SocketTimeoutException` build failures from `download.eclipse.org`.
- **Maven Network Resilience:** Configured Maven HTTP wagon and Aether automatic retry handlers (`retryHandler.count=3`) in GitHub Actions workflows to withstand transient CDN latency.
- **Runner Concurrency:** Added `concurrency: cancel-in-progress: true` in GitHub Actions CI to terminate superseded matrix runs automatically.
- **Dependabot Protection:** Configured `.github/dependabot.yml` ignore rules to protect pinned Maven plugins required by JitPack (`compiler`, `surefire`, `source`).

---

## [2.0.0] - 2026-10-18

### Overview

Wowool Java SDK v2.0.0 is a flagship major release delivering high-performance, idiomatic Java 22+ symbolic NLP capabilities. This release combines the raw speed of Project Panama Foreign Function & Memory (FFM) with Project Loom Virtual Threads, introduces a type-safe fluent Rule DSL, enriches `WowoolDocument` with spatial context windowing, and provides resilient multi-platform discovery across macOS and Linux architectures.

**Normalized Systems Theory (NST) Alignment:** The SDK architecture is formalized around the four core theorems of Normalized Systems Theory (Mannaert & Verelst) to eliminate combinatorial effects: strict Separation of Concerns (SoC) verified by ArchUnit DAG tests, Data Version Transparency (DVT) via immutable records and non-breaking API evolution, Action Version Transparency (AVT) via pluggable domain pipelines, and Separation of States (SoS) via confined Panama arenas and unpinned pipeline leases.

**100% Non-Breaking Backward Compatibility:** All existing v1.0.0 public APIs (`WowoolEngine`, `WowoolPipeline`, `DomainCompiler`, `LanguageIdentifier`, `WowoolDocument`, and the sealed `Annotation` hierarchy) remain completely functional without breaking changes.

---

### Added

#### 1. Type-Safe Fluent Rule DSL (`com.wowool.sdk.rule`)
- **Declarative Rule Builder (`WowoolRule`):** Construct syntactically validated Wowool extraction rules at compile-time using a fluent Java builder without manual string concatenation.
- **Pattern Combinators (`Patterns`):**
  - `Patterns.literal("...")`: Surface form exact matching.
  - `Patterns.lemma("...")`: Morphological stem and dictionary lemma matching.
  - `Patterns.property("...")`: Grammatical property and POS feature matching (e.g. `+noun`, `+verb`).
  - `Patterns.concept("...")`: Upstream semantic concept or entity matching (e.g. `Person`, `Organization`).
  - `Patterns.gap()`: Flexible wildcard gap matching intervening tokens (`..`).
  - `Patterns.choice(...)`: Logical disjunction between alternative patterns.
  - `Patterns.optional(...)`: Optional pattern matching.
  - `Sequence.of(...)`: Ordered sequential pattern grouping.
- **Direct Domain Compilation:** Integrated `compiler.compileRule(WowoolRule, Path, String)` and `compiler.compileRules(RuleSet, Path, String)` in `DomainCompiler` to compile rules directly into native binary `.dom` files.
- **Rule Bundling (`RuleSet`):** Group multiple `WowoolRule` instances into immutable rule sets for batch compilation.
- **JPMS Module Export:** Exported `com.wowool.sdk.rule` in `module-info.java`.

#### 2. Project Loom Virtual Threads & Stream Processing (`com.wowool.sdk`)
- **Concurrent Batch Analysis (`WowoolPipelinePool.analyzeBatch`):** Process document collections in parallel using unpinned Virtual Threads (`Executors.newVirtualThreadPerTaskExecutor()`), preserving input order.
- **First-Class Stream Pipelines (`analyzeStream`):** Lazy, high-throughput streaming analysis (`Stream<String> -> Stream<WowoolDocument>`) multiplexed across pooled pipeline instances.
- **Asynchronous Execution (`analyzeAsync`):** Non-blocking `CompletableFuture<WowoolDocument>` execution for reactive microservice architectures.
- **Unpinned Carrier Thread Execution:** Refactored pipeline internal locking to `java.util.concurrent.locks.ReentrantLock`, eliminating JVM monitor carrier thread pinning during native C-ABI downcalls.

#### 3. Spatial & Linguistic Navigation (`com.wowool.sdk.model.WowoolDocument`)
- **Spatial Windowing:**
  - `tokensBefore(Annotation span, int count)`: Retrieve the *N* tokens immediately preceding a span.
  - `tokensAfter(Annotation span, int count)`: Retrieve the *N* tokens immediately following a span.
  - `window(Annotation span, int margin)`: Extract a symmetric context window (preceding tokens + span tokens + following tokens).
  - `window(Annotation span, int beforeCount, int afterCount)`: Extract an asymmetric contextual token window.
- **Spatial Overlap Queries:**
  - `overlapping(Annotation span)`: Retrieve all annotations intersecting the span's character boundaries.
  - `overlappingTokens(Annotation span)`: Retrieve all tokens that overlap with the target span.
  - `overlappingEntities(Annotation span)`: Retrieve all entities intersecting the target span.
- **Convenience Linguistic Filtering:**
  - `tokensByLemma(String lemma)`: Filter document tokens by normalized dictionary lemma.
  - `tokensByPos(String pos)`: Filter tokens by part-of-speech tag.
  - `tokensByFlag(String flag)`: Filter tokens by morphological flags (e.g. `init-cap`).
  - `lemmas()` & `posTags()`: Set views of all distinct lemmas and POS tags present in the document.
  - `hasLemma(String)` & `hasPos(String)`: Fast boolean membership checks.
  - `findTokens(Predicate<TokenSpan>)`: Arbitrary functional predicate search over tokens.

#### 4. Resilient Multi-Platform Discovery & Diagnostics (`com.wowool.sdk.internal.ffi`)
- **Multi-Architecture Resolution:** Automated platform detection supporting Darwin (Apple Silicon `aarch64` and Intel `x86_64`) and Linux (`x86_64`, `aarch64`, Debian/Ubuntu multi-arch paths).
- **Actionable Diagnostics:** Rich diagnostic error messages generated when native shared libraries (`libwowool.*`) or linguistic models (`lxware/wowool`) are not found, listing detected OS/architecture, probed file paths, and step-by-step remediation instructions.

#### 5. Local Verification & Quality Gate Harness
- **Comprehensive Verification Script (`scripts/local-verify.sh`):** Unified local test harness supporting `--fast`, `--format`, and `--full` verification modes.
- **Bytecode Architecture Enforcement (`ArchitectureArchUnitTest`):** ArchUnit rules enforcing strict Directed Acyclic Graph (DAG) package dependencies and FFM native downcall encapsulation.
- **Deterministic Regression Testing (`DeterministicFingerprintTest`):** Cryptographic SHA-256 canonical output fingerprint verification guaranteeing bit-for-bit behavioral stability.
- **Reproducible Academic Benchmarks (`BenchmarkSuiteTest`):** Automated benchmark suite measuring P50/P90/P99 latency, tokens/sec throughput, and multi-core scaling metrics as reported in the published academic paper (DOI: `10.5281/zenodo.23441610`).

---

### Changed

- **`pom.xml`:** Version bumped from `1.0.0` to `2.0.0`.
- **`DomainCompiler`:** Added overloaded compilation methods accepting `WowoolRule` and `RuleSet`.
- **`WowoolPipeline`:** Converted `synchronized` method locks to `ReentrantLock` for unpinned Virtual Thread execution.
- **`README.md` & `docs/DEVELOPER_GUIDE.md`:** Updated with v2.0.0 architecture guides, fluent DSL examples, Virtual Thread patterns, OCI container configurations, and empirical Panama FFM benchmark tables.

---

## [1.0.0] - 2026-10-16

### Initial Release

- Initial public release of the official **Wowool Java SDK** powered by Java 22+ Project Panama (FFM API / JEP 454).
- Direct C-ABI native downcalls (`tir_api_*`) to `libwowool.3.3.2.dylib` / `libwowool.so` without intermediate JNI glue.
- **Core Components:**
  - `WowoolEngine`: Root factory managing native engine lifecycle and shared memory arenas.
  - `WowoolPipeline`: Sequential domain cascading over native language analyzers.
  - `WowoolPipelinePool`: Fixed-size pipeline pool with blocking leases for multi-threaded workloads.
  - `LanguageIdentifier`: Sub-millisecond multilingual text classification.
  - `DomainCompiler`: On-the-fly compilation of `.wow` domain syntax to binary `.dom` files.
- **Document Model:**
  - Sealed `Annotation` hierarchy: `TokenSpan`, `EntitySpan`, and `SentenceSpan`.
  - Immutable Java records with exhaustive pattern matching support.
  - Sentence-level entity and token containment queries.
- **Off-Heap Memory Management:**
  - Confined arena scopes (`Arena.ofConfined`) for zero-overhead, GC-free document parsing.
  - Reference counting integration (`tir_api_dec_ref`).

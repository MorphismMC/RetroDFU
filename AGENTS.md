# RetroDFU

RetroDFU patches and downgrades Mojang's DataFixerUpper jar for Java 8 on Minecraft 1.7.10 and 1.12.2.
Make compatibility changes in this repository. Keep `upstream/` pinned to the matching DFU commit.
Update `README.md` and `README.zh-CN.md` together when requirements or behavior change.

## Setup

- Run `git submodule update --init` after cloning. The included build in `upstream/` supplies
  `com.mojang:datafixerupper` for patching and control tests. Compile its tests in place.
- Run Gradle on JDK 25 or keep it auto-detectable for the included builds. The root build's
  Foojay resolver can provision JDK 8 for the game tests. Included builds resolve toolchains independently.
- `nix develop` supplies Git and both JDKs. `environment.yaml` uses the same locked shell for
  Devin Cloud initialization and submodule maintenance.
- Set the DFU release in `build.gradle.kts` and project dependency versions in `gradle/libs.versions.toml`.
  Get DFU's own dependencies from the included build.

## Development and verification

Run the narrowest relevant task while iterating. Run `./gradlew check :build-logic:check` before finishing.

| Command | Purpose |
| --- | --- |
| `./gradlew test --tests '*GuavaCompatTest'` | One compatibility suite on JDK 25 |
| `./gradlew testMc1122 --tests '*RoundtripTest'` | One upstream suite on Java 8 |
| `./gradlew -p build-logic test` | ClassPatcher unit tests |
| `./gradlew animalsnifferMain` | Verify the final jar against both games after patcher or API changes |
| `./gradlew :build-logic:check` | Plugin tests, validation, Spotless and detekt |
| `./gradlew build` | Assemble the jar and run root checks |

Format after editing code and again before committing. Keep `upstream/` outside Spotless and detekt.

- Java uses open-java-format. Run `git add -N . && ./gradlew formatDiff` for changed lines.
- Run `./gradlew spotlessApply` for Java and root Gradle scripts, and
  `./gradlew :build-logic:spotlessApply` for the included build. Kotlin uses ktfmt with `kotlinlangStyle`.
- Document public API contracts such as `@Adapter` and `@Stub`. For implementation code, use
  `//` beside the relevant logic only when the reason is hard to infer. Omit descriptions that repeat
  names, code or another overload. Update comments with the logic they explain. Preserve license notices.

## Java compatibility layer

- Keep project classes in `net.morphismmc.retrodfu` and bundled licenses in
  `src/main/resources/META-INF/licenses/`. Compile main and unit tests against the oldest supported
  APIs (Gson 2.2.4, Guava 17, Log4j 2.0-beta9 and fastutil 7.1.0).
- The games supply Guava 17 or 21. Minecraft 1.12.2 supplies fastutil 7.1.0. On 1.7.10 the
  test lane and downstream users supply fastutil separately. Keep game libraries out of the jar.
- Error Prone and NullAway check `compileJava` and `compileTestJava` in JSpecify mode. Mark nullable
  values and type bounds explicitly under `@NullMarked`. Keep JSpecify compile-only and analyzers
  on the compiler path. Compile upstream tests separately.
- `Log4jCompat` maps SLF4J Logger and LoggerFactory to Log4j Logger and LogManager and adapts
  fixed-arity info and warn calls to varargs. `GuavaCompat` and `FastutilCompat` bridge newer APIs.
  `TestMapCompat` supplies the seven-pair ImmutableMap factory for upstream tests.
- When upgrading DFU, verify that RecursiveTypeFamily and DataFixerUpper still use single-argument
  fastutil synchronized wrappers and lambdas defined for every key. The cache stubs lock the wrapper
  itself and skip the function's `containsKey`, which is abstract in fastutil 7.1.0.

## Patch rules and build logic

- `build-logic/` uses the Kotlin DSL plugin's embedded Kotlin. `RetroDFUPlugin` exposes `PatchJar`
  and `PatchFiles`. Register tasks and configure third-party plugins in the root build script.
  Keep task names aligned with their Kotlin variables. Declare inputs and outputs for both Gradle caches.
- `ClassPatcher` reads CLASS-retained annotations with ASM. Declare repeatable
  `@Adapter(from = "source.BinaryName", to = Target.class)` on a compatibility class. Use `$` for
  nested types. Apply each exact type mapping once with ClassRemapper before matching calls.
- Declare `@Stub` methods against the replacement types. Stubs must be public static methods in
  public classes. Keep internal helpers private or package-private. Instance stubs take the receiver
  first to preserve the operand stack and frames. Static calls require `staticOwner`.
- Match direct calls by invocation kind, literal owner, name and erased descriptor. Use `name`
  for an alias and `within` for a single binary caller name. Allow one rule per original signature.
  Review method handles and subtype calls separately when Animal Sniffer flags them.
- Local rules must match on every run. Shared adapters may go unused. Keep local and shared rule
  inputs relative-path sensitive so annotation edits invalidate cached outputs.

## Jar and test pipelines

1. `patchJar` applies main rules to the raw upstream jar, then merges project classes and licenses.
2. `downgradeJar` takes the patched jar as its input. JvmDG lowers class version 69 to 52
   and rewrites newer JDK calls. Keep references to `org/slf4j`, `java/lang/Record`,
   `java/lang/runtime/` and `StringConcatFactory` out of the final bytecode.
3. `shadeDowngradedApi` uses its default input and an empty classifier. It shades stubs under
   `net/morphismmc/retrodfu/shadow/jvmdg` and writes `build/libs/retrodfu-<version>.jar`.
4. `animalsnifferMain` checks the shaded jar against separate Java 8 signatures for each game.
   Keep game jars off its classpath because Animal Sniffer exempts classes it finds there.
   Reports go to `build/reports/animalsniffer/`.

| Root test task | Runtime and coverage |
| --- | --- |
| `test` | JDK 25, project tests against main output and the oldest dependencies |
| `testUpstream` | JDK 25 control, upstream CodecTests and RoundtripTest against the original jar |
| `testMc1710`, `testMc1122` | Java 8, both suites against the final jar and each game's libraries |

For the Java 8 lanes, `testDowngrade` processes both test trees before `testPatch` writes
`build/retrotest`. Apply downgraded test rules and import only type mappings from main.
Resolve test stubs from `jvmdowngrader-java-api:downgraded-8` on `retroTestRuntime`.
CI runs the included build's checks separately from the root build.

## Upgrades and publication

1. Follow Mojang's `version_manifest_v2.json` to the target Minecraft version JSON and find
   `com.mojang:datafixerupper` in its libraries. Match the release sources jar to an upstream
   commit by comparing `src/main/java`.
2. Run `git -C upstream fetch` and `git -C upstream checkout <commit>`. Update the submodule pin
   and root project version together. Recheck the game baselines against `upstream/build.gradle`.
3. Run both builds' checks, then `./gradlew publishToMavenLocal`. Keep version numbers out of the READMEs.

Publish `net.morphismmc:retrodfu:<version>` to Maven Local only. Include the final jar and the
sources jar with an empty dependency list and no Gradle module metadata. The sources jar includes
project sources and upstream's pre-patch sources, so redirected calls still appear in their original form.

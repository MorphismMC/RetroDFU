# RetroDFU

Make compatibility changes in this repository. Keep `upstream/` pinned to the matching DFU commit.
Write project files in idiomatic English. Update `README.md` when requirements or behavior change.
Give each instruction once. Avoid filler introductions and cross-references that repeat a heading.

## Setup

- Run `git submodule update --init` after cloning. The included build in `upstream/` supplies
  `com.mojang:datafixerupper` for patching and control tests. Compile its tests in place.
- Run Gradle on JDK 25 or keep it auto-detectable for the included builds. The root build's
  Foojay resolver can provision JDK 8 for the game tests. Included builds resolve toolchains independently.
- `nix develop` supplies Git and both JDKs. `environment.yaml` uses the same locked shell for
  Devin Cloud initialization and submodule maintenance.
- Set `release-as` in `release-please-config.json` for both Gradle and Release Please.
  Set project dependency versions in `gradle/libs.versions.toml`.
  Get DFU's own dependencies from the included build.

## Development and verification

Run the narrowest relevant task while iterating. Run `./gradlew check :build-logic:check` before finishing.

| Command | Purpose |
| --- | --- |
| `./gradlew test --tests '*GuavaCompatTest'` | One compatibility suite on Java 8 |
| `./gradlew testMc1122 --tests '*RoundtripTest'` | One upstream suite on Java 8 |
| `./gradlew -p build-logic test` | ClassPatcher unit tests |
| `./gradlew animalsnifferMain` | Verify the final jar against both games after patcher or API changes |
| `./gradlew :build-logic:check` | Plugin tests, validation, Spotless and detekt |
| `./gradlew build` | Assemble the jar and run root checks |

- Keep `upstream/` outside Spotless and detekt.
- Java uses open-java-format. Use `./gradlew formatDiff` for changed lines during development.
- Run `./gradlew spotlessApply` for Java and root Gradle scripts, and
  `./gradlew :build-logic:spotlessApply` for the included build. Kotlin uses ktfmt with `kotlinlangStyle`.
- Document public API contracts such as `@Adapter` and `@Stub`. For implementation code, use
  `//` beside the relevant logic only when the reason is hard to infer. Omit descriptions that repeat
  names, code or another overload. Update comments with the logic they explain. Preserve license notices.

## Java compatibility layer

- Keep project classes in `net.morphismmc.retrodfu` and bundled licenses in
  `src/main/resources/META-INF/licenses/`. Compile main and unit tests against the oldest supported
  APIs (Gson 2.2.4, Guava 17, Log4j 2.0-beta9 and fastutil 7.1.0).
- Keep game libraries out of the jar. Supply fastutil separately for Minecraft 1.7.10.
- Run Error Prone on main and project tests. Enable NullAway in JSpecify mode only for main.
  Keep JSpecify compile-only and mark nullable values and type bounds explicitly under `@NullMarked`.
- When upgrading DFU, verify that RecursiveTypeFamily and DataFixerUpper still use single-argument
  fastutil synchronized wrappers and lambdas defined for every key. The cache stubs lock the wrapper
  itself and skip the function's `containsKey`, which is abstract in fastutil 7.1.0.

## Patch mappings and build logic

- `build-logic/` uses the Kotlin DSL plugin's embedded Kotlin. `RetroDFUPlugin` exposes `PatchJar`
  and `PatchFiles`. Register tasks and configure third-party plugins in the root build script.
  Keep task names aligned with their Kotlin variables. Declare inputs and outputs for both Gradle caches.
- `ClassPatcher` reuses `PatchMappings` across runs. Create a fresh `ClassTransform` and
  `PatchReport` for each jar or directory batch to keep counts independent.
- `PatchMappings` reads CLASS-retained annotations with ASM. Declare repeatable
  `@Adapter(from = "source.BinaryName", to = Target.class)` on a compatibility class. Use `$` for
  nested types. Apply each exact type mapping once with ClassRemapper before matching calls.
- Declare `@Stub` methods against the replacement types. Stubs must be public static methods in
  public classes. Keep internal helpers private or package-private. Instance stubs take the receiver
  first to preserve the operand stack and frames. Static calls require `staticOwner`.
- Match direct calls by invocation kind, literal owner, name and erased descriptor. Use `name`
  for an alias and `within` for a single binary caller name. Allow one mapping per original signature.
  Review method handles and subtype calls separately when Animal Sniffer flags them.
- Report all mappings, including zero matches, in `build/reports/retrodfu/`. Unused mappings
  are informational. Reject invalid or duplicate declarations. Use relative path sensitivity
  for all mapping inputs so annotation edits invalidate cached outputs.

## Jar and test pipelines

1. Compile `main` and `test` with `--release 8`. `patchJar` applies main mappings to the raw
   upstream jar, then merges project classes and licenses.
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
| `test` | Java 8, project tests against main output and the oldest dependencies |
| `testUpstream` | JDK 25 control, upstream CodecTests and RoundtripTest against the original jar |
| `testMc1710`, `testMc1122` | Java 8, both suites against the final jar and each game's libraries |

Compile `src/upstreamTest/java` alongside the upstream tests on JDK 25. For the game tests,
`downgradeTestClasses` processes only `upstreamTest` before `patchTestClasses` writes
`build/retrotest`. Apply adapters and stubs from both main and the downgraded upstream tests.
Load project tests directly from the Java 8 test output.
Resolve test stubs from `jvmdowngrader-java-api:downgraded-8` on `retroTestRuntime`.

## Upgrades and publication

1. Follow Mojang's `version_manifest_v2.json` to the target Minecraft version JSON and find
   `com.mojang:datafixerupper` in its libraries. Match the release sources jar to an upstream
   commit by comparing `src/main/java`.
2. Run `git -C upstream fetch` and `git -C upstream checkout <commit>`. Update the submodule pin
   and root project version together. Recheck the dependencies for each game target against `upstream/build.gradle`.
3. Run both builds' checks. Review the match counts in `build/reports/retrodfu/patchJar.txt` and
   `build/reports/retrodfu/patchTestClasses.txt` before removing unused mappings.
4. Run `./gradlew publishToMavenLocal`. Release Please updates the
   dependency example in `README.md`. Keep the POM description in sync with the README introduction.

Publish `net.morphismmc:retrodfu:<version>` to MorphismMC from the release tag. Include the final jar and the
sources jar with an empty dependency list and no Gradle module metadata. The sources jar includes
project sources and upstream's pre-patch sources, so redirected calls still appear in their original form.

# AGENTS.md

RetroDFU repackages Mojang's DataFixerUpper to run on Java 8 with Minecraft 1.7.10 and 1.12.2 — the build
patches and downgrades the upstream jar rather than forking it. Maintainer notes below; user-facing docs are
in `README.md` and `README.zh-CN.md`, keep the two in sync.

Area notes: `src/AGENTS.md` covers the shipped sources (compat classes and unit tests); `build-logic/AGENTS.md` covers the included build (`ClassPatcher`, task types).

## Environment

- JDK 25 builds and runs the native test lane. JDK 8 runs the retro lanes.
- Toolchains resolve via auto-detection; the foojay resolver (`settings.gradle.kts`) auto-downloads what's missing —
  for the root build only, which is what covers the Java 8 lanes. Included builds resolve toolchains independently,
  so `upstream/`'s JDK 25 toolchain must already be installed: run Gradle on JDK 25 or keep one auto-detectable.
  Build cache and configuration cache are on, so task inputs/outputs must stay declared.
- Dependency versions live in `gradle/libs.versions.toml`; the project version (`version = "11.0.22"`, the DFU release
  it corresponds to) is in `build.gradle.kts`. DFU's own dependency versions come from the `upstream/` included build;
  never hand-copy them.
- `upstream/` is a git submodule for Mojang/DataFixerUpper, pinned to the commit matching the project version.
  `includeBuild("upstream")` makes its project substitute `com.mojang:datafixerupper` wherever the build requests it,
  so the patch input and the upstream test lane both consume the jar it builds from source. Its test tree
  is compiled in place (`sourceSets.upstreamTest` reads `upstream/src/test/java`) — nothing is vendored, and `check` needs no
  network for upstream. A fresh clone needs `git submodule update --init` before anything builds.

## Commands

```
./gradlew build                  # RetroDFU jar, API checks and test lanes
./gradlew check                  # animalsnifferMain, test + testUpstream + testMc1122 + testMc1710
./gradlew shadeDowngradedApi     # final jar -> build/libs/retrodfu-<version>.jar
./gradlew animalsnifferMain      # final jar API checks for both games
./gradlew formatDiff             # open-java-format: fix the lines in `git diff HEAD` only
./gradlew :build-logic:check     # detekt, Spotless, plugin validation and unit tests
./gradlew spotlessApply          # format Java and root Gradle scripts
./gradlew :build-logic:spotlessApply  # format plugin sources, tests and Gradle scripts
./gradlew testMc1122             # one Java 8 lane (testMc1710; `testUpstream` = JDK 25 control)
./gradlew testMc1122 --tests '*RoundtripTest'    # one upstream test class in a lane
./gradlew -p build-logic test    # ClassPatcher unit tests
./gradlew publishToMavenLocal
```

Use the narrowest command that exercises the change while iterating (one lane, one test class);
run `./gradlew check :build-logic:check` before finishing.

## Layout

- `src/`: everything shipped in the jar — compat classes and licenses — plus our unit tests. Details in `src/AGENTS.md`.
- `upstream/`: see Environment above. Its `src/test/java` (`CodecTests`, `RoundtripTest`) is upstream's checkout,
  compiled in place as the `upstreamTest` source set against upstream's real dependencies; every lane runs it.
- `build-logic/`: included build (Kotlin) providing the `retrodfu` plugin and the pipeline task types.
  Details in `build-logic/AGENTS.md`.
- `build.gradle.kts`: declares dependencies and wires the jar pipeline, API checks, test lanes,
  Java analysis, formatting and publication.
- `environment.yaml` initializes the Devin Cloud snapshot with Nix. The locked development shell
  supplies Git and both JDKs for submodule setup, `:build-logic:check` and the root `build`.
  Maintenance syncs the submodule through the same shell.

## Pipeline

```
patchJar             ASM over the upstream jar — type renames
                       (slf4j -> log4j2) + static redirects (newer
                       guava/fastutil members -> GuavaCompat/FastutilCompat,
                       fixed-arity log4j calls -> varargs)
                       — repacked with our classes
                       + licenses merged in
  -> downgradeJar      JvmDG: class major 69 -> 52, JDK 9+ API calls -> stubs
  -> shadeDowngradedApi  JvmDG api stubs shaded under net/morphismmc/retrodfu/shadow/jvmdg
  -> animalsnifferMain
```

- `patchJar` sits ahead of JvmDG's default chain rather than spliced inside it: it patches the raw upstream
  jar and merges the patched jar with our classes and licenses via `from`/`copy()`, the same shape JvmDG's own
  `DowngradeJar`/`ShadeJar` use. Only `downgradeJar`'s `inputFile` is overridden; `shadeDowngradedApi` keeps its
  default input and has an empty classifier, so its output is the final `retrodfu-<version>.jar`. Task names match
  their val names and carry no `retro` prefix — the whole build is retro.
- Both test trees go through the same pipeline in directory form (`testDowngrade` = `DowngradeFiles` over the
  `test` and `upstreamTest` outputs, then `testPatch` = `PatchFiles` over the downgraded tree,
  written to `build/retrotest`), so every retro lane runs downgraded and relocated
  code without a jar round-trip. JvmDG stub calls resolve from the `jvmdowngrader-java-api:downgraded-8` jar on
  `retroTestRuntime` — no shading step.

`@Stub` and `@Adapter` semantics and the runtime baselines are documented in `src/AGENTS.md`; patcher internals in
`build-logic/AGENTS.md`.

## Formatting

Spotless runs open-java-format for Java and ktfmt (`kotlinlangStyle`) for Kotlin sources and
Gradle Kotlin scripts. Run the formatters after editing code and again before committing.

For Java changes run `git add -N . && ./gradlew formatDiff`. For root Gradle scripts run
`./gradlew spotlessApply`. For Kotlin files under `build-logic/` run `./gradlew :build-logic:spotlessApply`.

## Comments

Code says what and how; comments say why — prefer expressive names and extracted methods first.

- Javadoc on every public/protected class, method and constant: open with one sentence on the architectural
  role, then define input boundaries, nullability, return states, thread-safety and side effects.
  `@param`/`@return`/`@throws` in order; drop tags that add nothing.
- Inline `//` (never `/* */` inside method bodies) for the non-obvious: business constraints, workarounds
  and their origin, tricky algorithms, hidden side effects or perf traps.
- Never comment what the syntax already says. Comments are code: update or delete them in the same change
  that edits the logic they describe.

## Gates (all part of `check`)

`spotlessCheck` enforces open-java-format and ktfmt. Each build owns its formatting tasks.
`:build-logic:detekt` analyzes the included build’s Kotlin sources and scripts. Keep `upstream/` out of both tasks.

`animalsnifferMain` checks the classes in the final shaded jar against two independent signatures.
Each combines the Java 8 API with one game's dependencies (`mc1710` or `mc1122`). Keep those jars
off the check classpath because Animal Sniffer exempts classes it finds there.
Reports go to `build/reports/animalsniffer/`.

## Test matrix

Upstream's `CodecTests` and `RoundtripTest` and our `src/test/java` compat unit tests run in these lanes:

- `testUpstream`: JDK 25, upstream's tests against the unmodified upstream jar. The control: a failure on a retro
  lane that also fails here is upstream's, not the downgrade's.
- `test`: JDK 25, our unit tests only, straight from the `main` output against the oldest baselines (guava 17,
  fastutil 7.1.0, gson 2.2.4, log4j 2.0-beta9). Fast feedback; not downgraded.
- `testMc1122`, `testMc1710`: both suites, downgraded and patched, against the final jar on Java 8 with each game's
  gson/guava/log4j/fastutil (the 1.7.10 lane supplies fastutil 7.1.0 itself, since the game ships none).

CI runs `:build-logic:check` separately from the root `build`.

## Upgrading upstream

1. Find the DFU version the target MC build uses: the version JSON (linked from the piston-meta v2
   `version_manifest_v2.json`) lists `com.mojang:datafixerupper` among its libraries.
2. Upstream tags no 11.x releases. On GitHub, find the commit whose `src/main/java` matches the new `-sources` jar.
3. `git -C upstream fetch && git -C upstream checkout <commit>`, and update `version` in `build.gradle.kts` to the
   release version that commit corresponds to.
4. `./gradlew check`. Re-confirm the game dependency baselines in `gradle/libs.versions.toml` still cover upstream's
   declared dependencies (`upstream/build.gradle`).
5. `./gradlew publishToMavenLocal`.

The READMEs carry no version number; touch them only if requirements or behavior change.

## Publishing

Coordinates: `net.morphismmc:retrodfu:<version>`. The publication contains the final jar and the sources jar, with an
empty dependency list and no Gradle module metadata. The sources jar carries upstream's pre-patch sources — they still
show `org.slf4j` and newer guava/fastutil calls that the bytecode redirects at build time. The target Maven repository
is not decided yet; until then it publishes to `mavenLocal` only.

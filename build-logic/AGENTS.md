# AGENTS.md

Notes for `build-logic/`, the included build providing the `retrodfu` plugin used by the root
`build.gradle.kts`. Sources are Kotlin under `src/{main,test}/kotlin` via the `kotlin-dsl` plugin
(embedded Kotlin, no catalog version); Spotless runs ktfmt with `kotlinlangStyle`. Run `./gradlew :build-logic:detekt`
from the repository root for Kotlin static analysis. Pipeline wiring and the test
matrix are in the root `AGENTS.md`; compatibility methods and their semantics are in `src/AGENTS.md`.

- `RetroDFUPlugin` exposes the patch task types to the root build script. Register pipeline tasks
  and configure third-party plugins in the root build. Run plugin checks in this included build.
- `ClassPatcher` discovers CLASS-retained `@Adapter` and `@Adapter.List` on types and `@Stub` on
  methods with ASM. Apply exact type mappings once with ClassRemapper before matching direct calls
  by static/instance kind, owner, name and descriptor. Instance receivers become the first argument
  of a static helper to preserve the operand stack and existing frames.
- `patchJar` reads main rules. `testPatch` reads downgraded test rules and imports only type mappings
  from main. Local rules must match on every run. Shared mappings may go unused in tests. Keep
  both input sets relative-path sensitive so annotation edits invalidate cached outputs.
- `task/` contains the Gradle wrappers `PatchJar` and `PatchFiles`.

## Validating changes

Unit tests live in `src/test/`; from the repo root run `./gradlew -p build-logic test`. After changing the
patcher, also run `./gradlew animalsnifferMain` — run `./gradlew :build-logic:check` for all plugin checks.

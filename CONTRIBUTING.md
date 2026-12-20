# Contributing to RetroDFU

If you cloned the repository without `--recurse-submodules`, run `git submodule update --init` to fetch DFU.

## Pre-commit formatting

Enable the hook once per clone.

```sh
git config --local core.hooksPath .githooks
```

Spotless formats staged Java and Kotlin files, including Gradle Kotlin scripts.

- For fully staged files, the hook also updates your working tree.
- For partially staged files, only the index changes. After committing, `git diff` may show
  formatting changes alongside your remaining edits.
- If the hook reformats files during `git commit -- <paths>`, review the changes and repeat the command.

To format the whole project, run `./gradlew spotlessApply :build-logic:spotlessApply`.

## Building and testing

Gradle compiles `main` and `test` with `--release 8`.

1. `patchJar` uses ASM to map SLF4J types to Log4j 2 and redirect Guava, fastutil and logging
   calls to compatibility methods. It then adds RetroDFU's classes and licenses.
2. `downgradeJar` uses JvmDowngrader to convert the patched jar to Java 8 bytecode (class version 52)
   and replace calls to newer JDK APIs with stubs.
3. `shadeDowngradedApi` bundles the required stubs under `net.morphismmc.retrodfu.shadow.jvmdg`.
4. `animalsnifferMain` checks the final jar separately against each game's libraries and Java 8.

| Gradle task | Runtime | Coverage |
| --- | --- | --- |
| `test` | Java 8 | RetroDFU unit tests with the oldest supported dependencies |
| `testUpstream` | JDK 25 | DFU's `CodecTests` and `RoundtripTest` against the original jar |
| `testMc1710`, `testMc1122` | Java 8 | RetroDFU unit tests and both DFU suites against the final jar and each game's libraries |

For the game tests, `downgradeTestClasses` converts `upstreamTest` to Java 8 bytecode.
`patchTestClasses` then applies adapters and stubs from both `main` and the downgraded
`upstreamTest` classes. The game tests load RetroDFU's unit tests directly from `test`.

## Pull requests

```sh
./gradlew :build-logic:check build
```

## Releases

Use Conventional Commits for changes that belong in the changelog. For a DFU upgrade, use
`feat: support DFU <version>` and update the `upstream` pin and `release-as` in `release-please-config.json`
together. Gradle reads the same version. Release Please maintains `.release-please-manifest.json`.

When upgrading DFU, review the match counts in `build/reports/retrodfu/patchJar.txt` and
`build/reports/retrodfu/patchTestClasses.txt`. A zero count means the mapping went unused
in that task. Check both reports before removing a mapping.

After a successful build on `main`, Release Please opens or updates a release PR for the
untagged DFU version. Merging it creates the GitHub release and tag `v<version>`. CI publishes
the tagged build to MorphismMC using `MORPHISMMC_MAVEN_USERNAME` and `MORPHISMMC_MAVEN_PASSWORD`.

# RetroDFU

Mojang's [DataFixerUpper](https://github.com/Mojang/DataFixerUpper) (DFU), repackaged to run on Java 8 with Minecraft
1.7.10 and 1.12.2.

## Requirements

Requires Java 8 or later.

| Game library | Minecraft 1.7.10 | Minecraft 1.12.2 |
|--------------|------------------|------------------|
| Gson         | 2.2.4            | 2.8.0            |
| Guava        | 17.0             | 21.0             |
| Log4j 2      | 2.0-beta9        | 2.8.1            |
| fastutil     | **Not provided** | 7.1.0            |

> [!WARNING]
> For Minecraft 1.7.10, add fastutil 7.1.0 or later to the classpath.

## Usage

<!-- x-release-please-start-version -->
```kotlin
repositories {
    maven("https://repo.morphismmc.net/releases")
}

dependencies { implementation("net.morphismmc:retrodfu:11.0.22") }
```
<!-- x-release-please-end -->

## Building

Run Gradle with JDK 25. Gradle downloads JDK 8 for the tests if needed.

```sh
git clone --recurse-submodules https://github.com/MorphismMC/RetroDFU.git
cd RetroDFU
./gradlew build
```

For an existing clone, run `git submodule update --init` to fetch DFU.

The build writes `build/libs/retrodfu-<version>.jar`. RetroDFU's main and test sources compile
with `--release 8`. The build runs the unit tests and DFU's downgraded `CodecTests` and
`RoundtripTest` on Java 8 with each game's dependencies.

The downgraded upstream tests use adapters and stubs from both `main` and `upstreamTest`.
When upgrading DFU, review the match counts in `build/reports/retrodfu/patchJar.txt` and
`build/reports/retrodfu/patchTestClasses.txt` for unused mappings.

## How it works

1. `patchJar` uses ASM to map SLF4J to Log4j 2 and redirect newer Guava, fastutil and logging calls to compatibility methods.
2. `downgradeJar` uses [JvmDowngrader](https://github.com/unimined/JvmDowngrader) to produce Java 8 bytecode (class version 52) and replace JDK 9+ API calls with stubs.
3. `shadeDowngradedApi` relocates the stubs to `net.morphismmc.retrodfu.shadow.jvmdg`.
4. `animalsnifferMain` checks the final jar against Java 8 and each game's libraries separately.

## License

RetroDFU uses the [MIT License](LICENSE). The jar includes license texts for these components in `META-INF/licenses/`.

- DataFixerUpper (MIT)
- JvmDowngrader `java-api` stubs (LGPL 2.1)
- Compatibility code derived from Guava and fastutil (Apache 2.0)

---

*RetroDFU is not affiliated with Mojang or Microsoft. Minecraft is a trademark of Mojang and Microsoft.*

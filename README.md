# RetroDFU

Mojang's [DataFixerUpper](https://github.com/Mojang/DataFixerUpper) (DFU), repackaged to run on Java 8 with Minecraft
1.7.10 and 1.12.2.

## Usage

Add the MorphismMC repository and RetroDFU to your `build.gradle.kts`.

<!-- x-release-please-start-version -->
```kotlin
repositories {
    maven("https://repo.morphismmc.net/releases")
}

dependencies {
    implementation("net.morphismmc:retrodfu:11.0.22")
}
```
<!-- x-release-please-end -->

> [!IMPORTANT]
> Minecraft 1.7.10 does not include fastutil. Add fastutil 7.1.0 or later to your classpath.

## Compatibility

RetroDFU requires Java 8 or later and uses the libraries bundled with Minecraft.

| Library  | Minecraft 1.7.10 | Minecraft 1.12.2 |
|----------|------------------|------------------|
| Gson     | 2.2.4            | 2.8.0            |
| Guava    | 17.0             | 21.0             |
| Log4j 2  | 2.0-beta9        | 2.8.1            |
| fastutil | —                | 7.1.0            |

## How it works

1. RetroDFU uses ASM to redirect SLF4J calls to Log4j 2 and adapt DFU to older versions of Guava and fastutil.
2. [JvmDowngrader](https://github.com/unimined/JvmDowngrader) converts the resulting bytecode to Java 8.
3. [Animal Sniffer](https://www.mojohaus.org/animal-sniffer/) verifies compatibility with Java 8 and each supported Minecraft version's libraries.

## Building from source

The build requires JDK 25. Gradle downloads JDK 8 for testing if needed.

```sh
git clone --recurse-submodules https://github.com/MorphismMC/RetroDFU.git
cd RetroDFU
./gradlew build
```

The resulting jar is available at `build/libs/retrodfu-<version>.jar`.

See [CONTRIBUTING.md](CONTRIBUTING.md) for development and testing instructions.

## License

RetroDFU is licensed under the [MIT License](LICENSE).

See [third-party licenses](src/main/resources/META-INF/licenses/) for bundled components.

---

*RetroDFU is not affiliated with Mojang or Microsoft. Minecraft is a trademark of Mojang and Microsoft.*

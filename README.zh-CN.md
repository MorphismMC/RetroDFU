# RetroDFU

[English](README.md) | 简体中文

将 Mojang 的 [DataFixerUpper](https://github.com/Mojang/DataFixerUpper)（DFU）重新打包，使其可在 Java 8 环境下配合
Minecraft 1.7.10 与 1.12.2 使用。

## 运行要求

需要 Java 8 或更高版本。

| 游戏自带的库 | Minecraft 1.7.10 | Minecraft 1.12.2 |
|--------------|------------------|------------------|
| Gson         | 2.2.4            | 2.8.0            |
| Guava        | 17.0             | 21.0             |
| Log4j 2      | 2.0-beta9        | 2.8.1            |
| fastutil     | **不提供**       | 7.1.0            |

> [!WARNING]
> 使用 Minecraft 1.7.10 时，需将 fastutil 7.1.0 或更高版本加入类路径。

## 使用

<!-- x-release-please-start-version -->
```kotlin
repositories {
    maven("https://repo.morphismmc.net/releases")
}

dependencies { implementation("net.morphismmc:retrodfu:11.0.22") }
```
<!-- x-release-please-end -->

## 构建

使用 JDK 25 运行 Gradle。若本地缺少测试所需的 JDK 8，Gradle 会自动下载。

```sh
git clone --recurse-submodules https://github.com/MorphismMC/RetroDFU.git
cd RetroDFU
./gradlew build
```

已有仓库可运行 `git submodule update --init` 获取 DFU 源码。

构建产物位于 `build/libs/retrodfu-<version>.jar`。构建时会在 Java 8 上分别使用两个游戏版本的依赖运行 DFU 的 `CodecTests` 和 `RoundtripTest`。

## 工作原理

1. `patchJar` 使用 ASM 将 SLF4J 映射到 Log4j 2，并将新版 Guava、fastutil 和日志 API 调用重定向到兼容方法。
2. `downgradeJar` 使用 [JvmDowngrader](https://github.com/unimined/JvmDowngrader) 生成 Java 8 字节码（class 版本 52），并将 JDK 9 及以上版本的 API 调用替换为桩代码。
3. `shadeDowngradedApi` 将桩代码重定位到 `net.morphismmc.retrodfu.shadow.jvmdg`。
4. `animalsnifferMain` 分别使用 Java 8 和两个游戏版本各自的依赖检查最终 jar 的 API 引用。

## 许可证

RetroDFU 采用 [MIT 许可证](LICENSE)。以下组件的许可证文本位于 jar 的 `META-INF/licenses/` 目录。

- DataFixerUpper（MIT）
- JvmDowngrader 的 `java-api` 桩代码（LGPL 2.1）
- 派生自 Guava 和 fastutil 的兼容代码（Apache 2.0）

---

*RetroDFU 与 Mojang 及 Microsoft 无关联。Minecraft 是 Mojang 和 Microsoft 的商标。*

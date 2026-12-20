# RetroDFU

[English](README.md) | 简体中文

将 Mojang 的 [DataFixerUpper](https://github.com/Mojang/DataFixerUpper)（DFU）重新打包，使其可在 Java 8 环境下配合
Minecraft 1.7.10 与 1.12.2 使用。

## 特性

- Java 8 字节码（class 版本 52），由 [JvmDowngrader](https://github.com/unimined/JvmDowngrader) 降级生成。
- 使用游戏自带的 Gson、Guava 和 log4j2；对较新 Guava / fastutil API 的调用会被重定向到兼容类。
- 两个游戏均不提供 slf4j，因此将其引用改写为两个游戏都自带的 log4j2 API。
- 通过上游自带的 `CodecTests` 和 `RoundtripTest` 测试，在 Java 8 上分别使用 1.7.10 与 1.12.2 的依赖运行。

## 运行要求

RetroDFU 仅在 Minecraft 1.7.10 与 1.12.2 上测试，其他版本未经验证。

需要 Java 8 及以上版本，并在 classpath 中提供下列库。表中为游戏自带的版本：

| 库       | 1.7.10     | 1.12.2 |
|----------|------------|--------|
| Gson     | 2.2.4      | 2.8.0  |
| Guava    | 17.0       | 21.0   |
| log4j2   | 2.0-beta9  | 2.8.1  |
| fastutil | **不提供** | 7.1.0  |

> [!WARNING]
> Minecraft 1.7.10 不提供 fastutil，需自行提供 7.1.0 及以上版本。

## 使用

```kotlin
repositories { mavenLocal() }

dependencies { implementation("net.morphismmc:retrodfu:<version>") }
```

## 构建

DFU 源码位于 `upstream/` 子模块，克隆时需一并获取子模块：

```sh
git clone --recurse-submodules https://github.com/morphismx/RetroDFU.git
```

对于已克隆的仓库，运行 `git submodule update --init`。

请使用 JDK 25 运行 Gradle；测试所需的 Java 8 工具链会自动下载。

```sh
./gradlew build
```

产物位于 `build/libs/retrodfu-<version>.jar`。构建时会运行 RetroDFU 的检查和测试。使用 `./gradlew :build-logic:check` 单独检查 Gradle 插件。

## 工作原理

构建依次执行以下步骤：

1. **`patchJar`** 使用 ASM 将 SLF4J 类型映射到 Log4j 2，并将新版 Guava、fastutil 和日志 API 调用重定向到兼容方法。
2. **`downgradeJar`**：将字节码转换为 Java 8，并将 JDK 9+ 的 API 调用替换为桩代码。
3. **`shadeDowngradedApi`**：将桩代码重定位到 `net.morphismmc.retrodfu.shadow.jvmdg`。
4. **`animalsnifferMain`** 分别对照 Java 8 与 Minecraft 1.7.10、1.12.2 各自的依赖检查最终 jar 的 API 引用。

## 许可证

RetroDFU 以 [MIT 许可证](LICENSE)发布。jar 中还包含：

- DataFixerUpper（MIT）
- JvmDowngrader 的 `java-api` 桩代码（LGPL 2.1）
- 派生自 Guava 和 fastutil 的兼容代码（Apache 2.0）

相应的许可证文本位于 jar 的 `META-INF/licenses/` 目录。

---

*RetroDFU 与 Mojang 及 Microsoft 无关联。Minecraft 是 Mojang 和 Microsoft 的商标。*

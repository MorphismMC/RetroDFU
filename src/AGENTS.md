# AGENTS.md

Notes for `src/` — everything shipped in `retrodfu-<version>.jar`.

## `main` source set

- `main/java/net/morphismmc/retrodfu/guava/GuavaCompat`, `.../fastutil/FastutilCompat`: the compatibility
  implementations, plus `Log4jCompat`. They compile on JDK 25 against the oldest game deps (gson 2.2.4,
  guava 17.0, fastutil 7.1.0, log4j-api 2.0-beta9) as `implementation`, so only members that exist on
  every supported game version resolve; the classes are then downgraded together with the rest of the jar.
  `animalsnifferMain` checks the final jar against both game signatures.
- `main/resources/META-INF/licenses/`: licenses of everything bundled.

## Java analysis

Error Prone and NullAway run during `compileJava` and `compileTestJava`. The package uses JSpecify
`@NullMarked` with NullAway's JSpecify mode. Mark nullable values and type bounds explicitly.
Keep JSpecify compile-only and the analyzers on the compiler path. Upstream tests compile separately.

## Jar constraints

- Shipped classes must live under `net/morphismmc/retrodfu/`.
- `org/slf4j`, `java/lang/Record`, `java/lang/runtime/` and `StringConcatFactory`
  references must never survive into the jar. JvmDG rewrites JDK 9+ call sites.

## Runtime baselines

Nothing is bundled: guava is provided by the game (17.0/21.0), fastutil is provided by 1.12.2 (7.1.0) while 1.7.10
ships none — the README tells downstreams to supply it there. The DFU call sites that postdate those baselines are
redirected to GuavaCompat/FastutilCompat, which stick to guava-17 / fastutil-7.1.0 APIs.

## Adapter and stub semantics

- Declare repeatable `@Adapter(from = "source.BinaryName", to = Target.class)` on a compatibility
  class. Use `$` for nested types. Each source maps once, before method matching. Declare stubs
  against the replacement types. Each local mapping must match at least one reference.

- Annotate a public static helper in a public class with `@Stub`. For instance calls the
  first parameter is the receiver. For static calls use `@Stub(staticOwner = ImmutableMap.class)`.
  The erased helper signature supplies the descriptor. Set `name` for an alias and `within`
  for a single binary caller class name. Each original signature has one rule.

- `Log4jCompat` maps SLF4J Logger and LoggerFactory to Log4j Logger and LogManager.
  Log4jCompat adapts fixed-arity info and warn calls to the varargs overloads on 2.0-beta9.
- The two synchronizedComputeIfAbsent helpers lock the single-argument fastutil wrappers used by
  DataFixerUpper and RecursiveTypeFamily. Check the lock choice when upgrading upstream.
- Direct call redirects match literal owners and descriptors. Method handles and calls through
  subtypes need separate review when Animal Sniffer flags them.
- TestMapCompat supplies the seven-pair ImmutableMap factory to downgraded upstream tests.

## `test` source set

`test/java` holds our own tests: the `GuavaCompat`/`FastutilCompat` unit tests, which compile against
the same old-API baselines as main — members absent on any lane's deps fail at compile time.
`test` runs them on JDK 25 straight from the `main` output; the retro lanes run them downgraded next to upstream's
`upstreamTest` tree (see the root `AGENTS.md`), so the compat classes are also exercised against the real game
dependencies on Java 8.

## Validating changes

`./gradlew animalsnifferMain` checks API compatibility without running lanes; before finishing, run a game lane
(`./gradlew testMc1122` or `testMc1710`, `--tests '*Name'` for one class) — `check` runs every lane.
Java style is enforced by open-java-format: `./gradlew formatDiff` fixes the lines you changed,
`./gradlew spotlessApply` everything; `spotlessCheck` runs in `check`.

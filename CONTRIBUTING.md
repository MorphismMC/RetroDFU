# Contributing to RetroDFU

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

## Pull requests

```sh
./gradlew :build-logic:check build
```

CI runs both builds, including Spotless checks, on pull requests and pushes to `main`.
Update both READMEs when user-facing behavior changes.

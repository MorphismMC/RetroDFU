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

## Releases

Use Conventional Commits for changes that belong in the changelog. For a DFU upgrade, use
`feat: support DFU <version>` and update the `upstream` pin and `release-as` in `release-please-config.json`
together. Gradle reads the same version. Release Please maintains `.release-please-manifest.json`.

After a successful build on `main`, Release Please opens or updates a release PR for the
untagged DFU version. Merging it creates the GitHub release and tag `v<version>`. CI publishes
the tagged build to MorphismMC using `MORPHISMMC_MAVEN_USERNAME` and `MORPHISMMC_MAVEN_PASSWORD`.

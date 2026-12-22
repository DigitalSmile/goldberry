# Qualify and promote a toolchain catalog

The [nightly catalog](cross-compilation.md#nightly-candidates) describes
measured inputs. A separate reviewer decides which directions have enough
evidence to sign. The [promotion workflow](../.github/workflows/catalog-promotion.yml)
accepts a signed ZIP digest. It has no signing key.

## Collect evidence

Use the same Git commit, CE release and candidate ZIP for the
[Counter and Showcase comparisons](../native/cross/e2e/README.md).
Check the two workflow runs and their artifact digests before copying
any reports. Keep the original JSON bytes from `reports/e2e/` inside
the respective `smoke-<target>` artifacts. In a private review directory
place the following files for each direction being reviewed.

| Relative path | Source |
|---|---|
| `counter/<host>-to-<target>.json` | Counter comparison, including the native control |
| `showcase/<host>-to-<target>.json` | Showcase CPU or GPU comparison, including the native control |
| `supplemental/<host>--<target>--<tag>.json` | Reviewed [full route checks](cross-compilation.md#automatic-updates) |

Each supplemental file requests one foreign, locally linked route. Collect
the minimal main, native library with a dependency, OS, binary inspection
and visible interaction results from dedicated tests. Check the actual
target versions against the supported floor and current release. Keep
the raw logs with the review. A smoke comparison alone cannot supply
these test results.

The supplemental JSON object requires these fields.

| Fields | Value |
|---|---|
| `host`, `target`, `tag` | The three parts of the filename, for example `windows-x64`, `linux-x64`, `graal-25.6.5.1` |
| `sourceRevision`, `catalogSha256` | Full Git revision and lowercase SHA-256 of the schema 2 candidate ZIP |
| `counterReportSha256`, `showcaseReportSha256` | Lowercase SHA-256 of each **JSON file**, including its original line endings |
| `minimumOs`, `currentOs` | Distinct tested versions beginning with `Linux-`, `Windows-` or `macOS-` as appropriate |
| `tests` | Array of individually passed [required checks](cross-compilation.md#moving-catalog) |
| `result` | `passed` only after the reviewer confirms the full set |

The review directory is a trust boundary. The producer checks consistency
and coverage. The reviewer must authenticate the runs and judge the OS
versions and test results.

## Prepare the signing inputs offline

Place the checked candidate at
`native/gradle-plugin/build/toolchains/goldberry-toolchains.zip`.
Use JDK 25 and a populated Gradle cache. Set `GOLDBERRY_CATALOG_SHA256`
and `GOLDBERRY_CATALOG_SOURCE_REVISION` from the trusted run. Set
`GOLDBERRY_CATALOG_REPORTS` to the review directory and
`GOLDBERRY_CATALOG_EVIDENCE` to a **new** directory under an existing
private parent. Run from the repository root.

```sh
./gradlew --offline --no-daemon -Pgoldberry.skipNative=true :native:gradle-plugin:qualifyCrossCatalog
```

Both applications and their controls must report success for the same
route. The task checks the ZIP, ABI and manifest hashes, then binds both
executables, both manifest hashes and all three report digests into the
evidence. It writes the directory only after the full batch passes. A
failed batch does not replace prior evidence.

After review and authorization, follow the [offline signing procedure](cross-compilation.md#sign-a-reviewed-catalog).
Use `"routes": "qualified"` in the policy and preserve the previous
signed decision and all withdrawals. Transfer only the signed ZIP to a
separate trusted publisher. Keep the private key off CI and the publisher.

## Rehearse and promote

1. **Before any external write**, provision the trusted X.509 DER public
   key independently. Set the repository variable
   `GOLDBERRY_CATALOG_PUBLIC_KEY_BASE64` to its Base64 encoding. Configure
   the `toolchain-stable` GitHub environment for the default branch with
   required reviewers and prevent self-review. The workflow names the
   environment. Repository administrators configure its protection rules.
2. **Stage only with publication authorization.** On the networked publisher
   place the signed ZIP at `native/gradle-plugin/build/toolchains/signed/goldberry-toolchains.zip`.
   Set `GOLDBERRY_CATALOG_PUBLIC_KEY` to the public key path and supply
   `GITHUB_ACTOR` and `GITHUB_TOKEN` with package write access. With GraalVM
   CE 25, run `./gradlew --no-daemon -Pgoldberry.skipNative=true :native:gradle-plugin:stageCrossCatalog`.
   This publishes the ZIP by digest and checks anonymous retrieval.
   Both `nightly` and `stable` remain unchanged.
3. **Rehearse without writes to GHCR.** Dispatch **Verify or promote a signed
   toolchain catalog** on the default branch with the signed ZIP SHA-256
   and `rehearse`. Inspect the verified revision, expiry, routes and withdrawals.
   Equivalently, set `GOLDBERRY_CATALOG_SHA256` to the **signed** ZIP digest
   and `GOLDBERRY_CATALOG_PUBLIC_KEY` to the public key path, then run
   `./gradlew --no-daemon -Pgoldberry.skipNative=true :native:gradle-plugin:verifyCrossCatalog`
   in a fresh checkout. This pulls anonymously and refuses to replace a
   different signed ZIP.
4. **Promote only when authorized.** Dispatch again with the same digest
   and `promote`. The protected job repeats verification after approval
   and serializes the [stable update](cross-compilation.md#moving-catalog).
   If the registry has advanced, review the new history before proceeding.
   Recovery requires a higher signed revision and every earlier withdrawal.

To rehearse the whole procedure locally without external writes or production
keys, use the fixture reports, ephemeral test keys and loopback registry.

```sh
./gradlew --offline -Pgoldberry.skipNative=true :native:gradle-plugin:test \
    --tests '*QualifyCatalogTest' --tests '*SignCatalogTest' --tests '*PublishCatalogTest'
```

---
name: dependency-health
description: Report every dependency in Payment Gateway — backend, web, platform and container images — with its current version, latest release, end-of-support date, and whether it is deprecated, abandoned or approaching EOL. Also cross-checks the instruction files against what is actually installed. Run before planning an upgrade, at the start of a maintenance cycle, or when deciding whether a library is safe to keep.
---

# Dependency and support-lifecycle report

Answers four questions across the whole repo:

1. What do we depend on, and at which version?
2. What is the latest release?
3. When does support end?
4. What is already deprecated, abandoned, or about to fall out of support?

## Run it

```bash
java .claude/skills/dependency-health/scan.java
```

From the repo root. JDK 21+ (e.g. JDK 21 or JDK 25) — single-file source launch, no build, no dependencies.
Takes about 10 s on a normal connection — it makes live network calls and downloads
some large registry documents (vite's is ~40 MB). No arguments.

**Nothing about versions or dates is hardcoded.** Versions come from `backend/pom.xml`, every
`package.json` in the workspace (such as `frontend/package.json`), the compose/Dockerfiles and any native build files;
support dates from endoflife.date; latest releases from Maven Central and the npm
registry. A cached date would be wrong within weeks, which is the whole failure this
skill exists to avoid.

npm modules are **discovered**, not listed: if a root `package.json` with `workspaces` exists,
it decides what gets scanned; otherwise it discovers standalone modules like `frontend/`.
A native block appears for each workspace that depends on `react-native`.

Installed versions are read by walking `node_modules` the way Node resolves — module
first, then the workspace root. Reading only the root tree reports the wrong version
whenever a workspace shadows the hoisted copy.

### Sources

| Data | Source |
|---|---|
| Declared versions | `backend/pom.xml`, every workspace `package.json` (e.g. `frontend/package.json`), `docker-compose*.y*ml`, `Dockerfile*`, `.github/workflows/*` |
| Installed versions | `node_modules/<pkg>/package.json`, resolved module-first |
| EOL / LTS dates | `endoflife.date/api/v1/products/<slug>` |
| Latest Java artifacts | `repo1.maven.org/maven2/<path>/maven-metadata.xml` |
| Latest npm + deprecation + last publish | `registry.npmjs.org`: the full document for packages Expo doesn't own, since only it carries publish times; the abbreviated one for the rest |
| What the Expo SDK pins | `api.expo.dev/v2/sdks/<sdk>/native-modules`, overlaid with `relatedPackages`, `expoVersion`, `facebookReactNativeVersion` and `facebookReactVersion` from `api.expo.dev/v2/versions/latest` (the same merge `expo install --check` does). Offline: the installed `expo/bundledNativeModules.json` |
| Deliberate pins | the root `package.json` `overrides`; the dependencies and peerDependencies of each direct dependency's installed `package.json` |
| Android toolchain | `node_modules/react-native/gradle/libs.versions.toml`, overridden by `expo-build-properties` in `app.json` |
| iOS / Gradle | `expo-build-properties`, `ios/Podfile.properties.json`, `ios/Podfile`, `ios/Podfile.lock`, `android/gradle/wrapper/` |
| Instruction version claims | bold text in `CLAUDE.md`, `.claude/CLAUDE.md`, `AGENTS.md` and `.claude/rules/*.md` |

Slugs that exist: `eclipse-temurin`, `spring-boot`, `spring-framework`, `nodejs`, `postgresql`, `mysql`,
`redis`, `rabbitmq`, `apache-kafka`, `react`, `nginx`, `react-native`, `android`, `ios`, `kotlin`,
`gradle`. There is **no** `java`, `vite` or `expo` product — Java is tracked as
`eclipse-temurin` (matching container images); Vite and the Expo SDK have no EOL feed,
so Vite is judged on version drift and Expo against its own published SDK pins.

`android` cycles are Android **OS releases** (16, 17), not API levels; the API level sits
in `custom.apiVersion`, so `compileSdk`/`targetSdk` are matched through that field.

## Reading the output

| Tier | Meaning | Response |
|---|---|---|
| `EOL` | Past its end-of-support date, or formally deprecated by the maintainer | Fix deliberately. No security patches are coming |
| `STALE` | No release in over two years, but not formally deprecated | Judgement call — see below |
| `RISK` | A major version behind, support ends within 180 days, or off the version the Expo SDK requires | Plan the upgrade; read the migration notes first |
| `DRIFT` | Patch or minor behind | Routine; batch these |
| `PINNED` | Behind latest on purpose: held by the root `overrides` or by another dependency's range | Leave it — see below |
| `OK` | Current and supported | — |
| `?` | No support data, or the image tag carries no version (`nginx:alpine`) | Pin a real version if it matters |

## What it decides for you, and how

Two whole classes of false positive are resolved before you see the table. Both are
computed live, from the installed tree — neither is a hand-maintained exclusion list.

- **`PINNED` — held on purpose.** A package that is behind latest is marked `PINNED`, not
  `DRIFT` or `RISK`, in three cases:
  - **The root `overrides` hold it.**
  - **It's a hoisting mirror:** a range copied exactly from another direct dependency.
  - **Another direct dependency's range excludes latest.**

  Bumping any of these desyncs it from the thing it exists to satisfy. Two exclusions:
  workspace packages never count as the holder, and a package already at latest is plain `OK`.
- **Expo owns the version.** For anything the SDK pins, npm's `latest` is noise —
  `expo-build-properties` reads as "56 majors behind" only because the package realigned
  to SDK numbering. These are judged against Expo's own pins instead, merged the way
  `expo install --check` merges them, so the two agree.

  The merge includes the SDK's `relatedPackages`, which is where `typescript` is pinned
  (`~6.0.3` for SDK 58). A TypeScript major bump therefore shows up here as `RISK`
  ("off Expo SDK pin"), not as an upgrade npm says is available. devDependencies are
  covered too.

`Android minSdk` and the iOS deployment target are reported in the native block, never as
findings: each is the oldest OS you support, so its being EOL is the point of setting it,
not a problem to fix. `compileSdk` and `targetSdk` are findings when their Android release
is EOL or close to it.

The `Podfile.lock` line compares the `React-Core` that `ios/` was built with against the
installed `react-native`. A mismatch means the local `ios/` predates an upgrade and needs
`npx expo prebuild --clean`. It's printed, not raised as a finding: `ios/` is gitignored,
and EAS builds regenerate it.

Kotlin and the Android toolchain come from **react-native's** version catalog, not from
this repo. They are labelled with that source because you cannot upgrade them
independently — only a React Native bump moves them, and RN habitually ships a Kotlin
that Kotlin itself has already retired. Read those rows as context, not as a task.

## What it cannot decide for you

- **`STALE` is a signal, not a verdict.** A small, finished library can be stable rather
  than abandoned. Check whether the repo is archived, whether issues go unanswered, and
  whether a maintained fork exists. npm's `deprecated` flag misses abandoned packages
  entirely — that is exactly why the last-publish date is reported. It comes from the
  publish times, not from the registry's `modified` field, which metadata-only edits also
  move. A stale package stays `STALE` even when it's also a mirror: `invariant` is pinned by
  `react-native` and hasn't been released since 2018.
- **Security advisories aren't in this report.** Run `npm audit` for those. `AGENTS.md`
  records the one that stays open on purpose: `@grpc/grpc-js` under Firebase's JS SDK. npm
  `overrides` can't reach packages that only a workspace depends on, and that code is
  never in the app bundle.
- **A major version behind is not automatically wrong.** Check the migration cost against
  the benefit, and check `AGENTS.md` first: some versions are pinned deliberately.
- **A shared library is one upgrade, not several.** Lingui is declared in the root, the
  mobile app, the web app and `packages/core`; the `where` column shows the full blast
  radius. Take those together or not at all.
- **The instruction cross-check reports both directions**, and cannot tell you which side
  is wrong:
  - A `DRIFT:` line (with `file:line`) means an instruction file states a version that is
    not what the repo has.
  - A `MISMATCH:` line means it describes a library that is not a dependency anywhere.

  Either the instruction or the code should change. Only **bold** text counts as a version
  claim — `**React 19.3.0**`, or `Expo SDK **58.0.25**`. That's how the instruction files
  state versions, and it keeps prose like "stay on TypeScript 6 until…" from being read as
  one. A claim matches when it's the repo's version or a prefix of it (`TypeScript 6` ↔
  6.0.3). To check a new label, add it to `CLAIMS` in `scan.java`.

## After running it

- Report `EOL` and `STALE` findings first — those are the ones that will not fix themselves.
- Resolve any instruction cross-check output. Do not leave it inconsistent — a wrong
  instruction makes an agent write code against a version or a library that is not there.
- Do not upgrade anything as part of running this skill. This reports; upgrading is a
  separate, deliberate change with its own testing.
- If an upgrade changes a version named in `CLAUDE.md`, `.claude/CLAUDE.md` or `.claude/rules/*.md`,
  update the documentation so the instructions match reality again.

## Extending it

To track another platform component, add its endoflife.date slug to `EOL_PRODUCTS` in
`scan.java` and, if it comes from a container image, add the image-name → slug mapping to
`IMAGE_SLUGS`. Confirm the slug returns HTTP 200 first:

```bash
curl -s -o /dev/null -w "%{http_code}\n" https://endoflife.date/api/v1/products/<slug>
```

A new npm module needs no change at all — add it to the root `workspaces` and it is
scanned on the next run.

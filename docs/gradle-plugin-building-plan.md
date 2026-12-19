# Managed guest builds for the Goldberry application plugin

This proposal covers local virtual machines for builds targeting another desktop.
Use the [consumer guide](snapshot/goldberry-gradle-plugin.md) for the existing
host tasks and GitHub Actions workflow. Their remaining release checks are in
the [Gradle plugin plan](gradle-plugin-plan.md). Track implementation in
[Gradle plugin progress](gradle-plugin-progress.md#managed-guest-builds).
The [doctor](snapshot/goldberry-gradle-plugin.md#check-a-managed-guest-plan)
checks guest declarations and candidate archive pins. The
[compiler rehearsal and engine probe](verification.md#managed-guest-toolchain-and-engine)
run independently. The packaged worker supports separate offline
[JVM](verification.md#linux-guest-application-job) and
[Native Image](verification.md#linux-native-guest-counter) counter jobs.
The [NoCloud rehearsal](verification.md#linux-x64-cloud-image) uses a
dated Ubuntu image and a separately staged compiler archive.
The [engine release path](verification.md#guest-engine-releases) packages
workers independently and resolves one verified host archive on request.
The [Linux x64 task](snapshot/goldberry-gradle-plugin.md#build-in-a-linux-x64-guest)
prepares a disk, stages the application and dependencies, and returns
its distribution and reports. See [automatic builds](verification.md#automatic-linux-x64-guest-builds)
and [custom tasks](verification.md#managed-linux-x64-application-build).
The [ELF checks](verification.md#linux-x64-guest-elf-inspection) cover
staged libraries and returned Linux x64 distributions.
The [ARM64 recipe](verification.md#linux-arm64-guest-builds) uses a
separate Ubuntu image and a custom application task on Linux x64.
The rest of the task and platform matrix is proposed.

**Purpose:** build, test and package applications written with Goldberry on the developer's machine, using managed guest environments and an FFM-integrated VM runtime.

**Primary hosts:** Linux AMD64 and Apple Silicon macOS. Linux ARM64 is an additional host package subject to its own validation.

**Application targets:** Linux AMD64, Linux ARM64, Windows AMD64 and macOS ARM64.

**Image strategy:** Route B — obtain OS installation inputs and create the final toolchain images on the user's machine.

**Scope of this document:** the application plugin, runtime packages, guest image preparation, project execution, native dependency packaging, tests and delivery milestones. This is not a plan to rebuild the Goldberry framework as part of each application build.

### Navigation

- [Product contract](#1-product-contract-and-implementation-principles)
- [Evidence and unresolved gates](#2-evidence-assumptions-and-unresolved-gates)
- [Architecture](#3-architecture)
- [Gradle API](#4-public-gradle-api)
- [Task model](#5-gradle-task-model-and-execution-lifecycle)
- [Workspace staging](#6-workspace-snapshot-and-artifact-transport)
- [FFM engine](#7-native-engine-and-ffm-implementation)
- [Image recipes](#9-image-recipes-and-provisioning)
- [Native dependency implementation](#11-native-dependency-implementation)
- [Packaging and runtime validation](#13-platform-packaging-and-inspection)
- [Cache and recovery](#14-cache-identity-persistence-and-recovery)
- [Verification strategy](#16-verification-strategy)
- [Implementation roadmap](#17-implementation-roadmap-and-work-packages)
- [Release criteria](#19-definition-of-done-and-release-claims)
- [Source register](#23-source-register)

---

## 1. Product contract and implementation principles

The product should let an application developer declare target platforms, select a managed GraalVM toolchain, add application-specific native libraries, and run local Gradle tasks that return runnable target distributions and test reports.

The normal user workflow should be:

1. Apply the Goldberry application plugin.
2. Declare the application entry point and ordinary Java dependencies.
3. Select the required application targets.
4. Declare additional native runtime libraries, if the application needs them.
5. Run a target-specific or aggregate Goldberry task.
6. Reuse locally cached environments on subsequent builds.

### 1.1 Three independently versioned objects

| Object | Contents | Rebuilt or replaced when |
| --- | --- | --- |
| Host runtime package | Worker Java runtime, shared QEMU engines, FFM adapter, disk/image utilities, firmware and native dependencies | Host-runtime release or compatibility revision changes |
| Reusable guest environment | OS, GraalVM, platform compiler/SDK, guest agent and declared environment provisioning | OS/toolchain/recipe/provisioning identity changes |
| Application build instance | Writable VM state, staged project, selected native inputs, Gradle execution state, outputs and reports | An application job is allocated or its tracked inputs change |

Application sources must not be baked into the reusable toolchain image. Editing Java, Kotlin, KDL, CSS or application-native code must not require reinstalling the OS.

### 1.2 Required behavior

| ID | Requirement | Observable acceptance condition |
| --- | --- | --- |
| R01 | Build the user's application | A sample application is built from its own project and Wrapper |
| R02 | Execute application builds locally | Compilation and tests run in a local guest; no hosted build service is required |
| R03 | Create final images on the user's machine | Recipes produce and validate local environments from approved inputs |
| R04 | Integrate the VM engine through FFM | A packaged Java worker loads the actual shared engine and runs a guest |
| R05 | Cover the four target identities | Each advertised target has a passing end-to-end acceptance record |
| R06 | Reuse Native Build Tools | Existing application and graalvmNative settings remain authoritative |
| R07 | Package custom runtime libraries | A custom FFM dependency and its supporting library work in the distribution |
| R08 | Support native libraries built in the guest | A declared producer task executes only in the selected guest |
| R09 | Keep Gradle configuration predictable | Project configuration does not start VMs or resolve/download runtime assets |
| R10 | Reuse images independently of application sources | A source-only edit preserves the ready environment identity |
| R11 | Report failures by stage | Image, VM, Gradle, native dependency and packaging errors remain distinguishable |
| R12 | Validate the distributable product | A moved bundle runs against the declared runtime baseline |

### 1.3 Initial scope

The first implementation should include:

- Managed guest environments and local VM execution.
- Kotlin and Groovy DSL access through standard Gradle model types.
- Runtime native dependencies from files, repository artifacts and guest task outputs.
- Directory and ZIP distributions.
- JVM tests, Native Image tests and an explicitly configured packaged smoke test.
- Progress, cancellation, diagnostics, target-specific outputs and useful cache reuse.
- A guided macOS first-setup flow if unattended account bootstrap is not yet solved.

Later features should have separate milestones: installer formats, macOS application bundles and notarization, arbitrary binary repair, advanced native linking DSLs, embedded-library extraction, memory snapshots, warm VM pools, remote execution and additional target operating systems.

The application build itself should not require an installed QEMU command, Vagrant, Lima, Tart, Packer or an external CI account. Maintainers will still need to produce and validate the platform-specific native runtime packages that the plugin downloads.

## 2. Evidence, assumptions and unresolved gates

### 2.1 Existing components versus new work

| Component | Established upstream capability | Work owned by Goldberry |
| --- | --- | --- |
| UTM QEMU fork | Shared QEMU and shared qemu-img build targets | Adapt the embedding work to the chosen Reims revision and Linux builds |
| Reims QEMU and Ambrosia | macOS-capable machine/boot work | Combined shared build, packaging and host/guest qualification |
| libarchive | C API for ISO9660 media | FFM bindings and Linux/Windows seed helpers |
| reims-restore | Rust library with restore, progress, cancellation and finalization | Stable C ABI, Java integration and resumable orchestration |
| Native Build Tools | Gradle application and native-test integration | Target-guest orchestration and dependency staging |
| Project Wrapper | Project-owned Gradle distribution selection | Staging, caching and compatibility checks inside guests |

UTM documents shared QEMU and a process-isolated macOS launcher.
The pinned Reims branch needs a [local port](../native/guest-engine/README.md)
to expose the shared build targets. The private Linux build leaves
runtime packaging and macOS qualification open.
[UTM architecture][S02], [UTM build options][S03], [UTM build definitions][S04], [Reims build definitions][S05].

### 2.2 Gates that must remain explicit

1. **Shared-engine merge gate:** compile, load and run the combined QEMU through FFM on the intended hosts.
2. **Distributed macOS runtime gate:** validate the actual signed worker package using HVF, not only a development launch.
3. **Windows TPM gate:** validate the chosen embedded TPM backend and its state lifecycle.
4. **macOS provisioning gate:** account creation and agent bootstrap are separate from restoring an IPSW.
5. **Runtime-loading gate:** primary and supporting native libraries must work in both JVM and Native Image execution.
6. **Clean-runtime gate:** application packages must run without optional development packages satisfying undeclared dependencies.

Current reims-restore work reaches the initial macOS setup flow; it is not by itself a complete unattended application-build image factory. The Rust API and restore design are reusable inputs to the implementation. [Restore pipeline][S06], [Restore design][S07].

### 2.3 Toolchain compatibility policy

Treat the host Gradle JVM, FFM worker runtime, guest Gradle JVM and application GraalVM as separate concerns, even when the first supported profile uses Java 25 for several of them.

- Pin the FFM worker runtime and distribute it as part of the host runtime package.
- Start guest qualification with GraalVM 25 and a Wrapper version compatible with Java 25.
- The Gradle compatibility table lists Java 25 support from Gradle 9.1.0; use that as an initial guest baseline, not a promise that every newer release is automatically tested. [Gradle compatibility][S01].
- Preserve Java 17 daemon bytecode for the plugin. Use JDK 25 to compile it.
  Start host planning checks at Gradle 9.2.0 and repeat on the repository
  Wrapper. Keep FFM classes out of the plugin's public API.
- Maintain an explicit tested matrix for Gradle, Native Build Tools, GraalVM, guest OS profile, worker ABI and backend release.
- Validate explicit project toolchain selections inside the guest. Do not silently replace an incompatible javaLauncher or copy a host JDK path into the guest.

The initial profile pairs the project's Gradle 9.1.0 Wrapper with
GraalVM Community 25.4.4.1.1 and Native Build Tools 1.1.21. The doctor
knows the expected archive name and SHA-256 for each of the four targets.
The [Linux x64 rehearsal](verification.md#managed-guest-toolchain-and-engine)
runs on the host. Repeat it inside the guest with its own SDK and compiler
before advertising support. [Task ownership](snapshot/adr/0816-one-plugin-owns-the-native-tasks-in-each-project.md)

Native Image requires platform compiler and SDK components in addition to GraalVM. Those belong to the standard recipe. Application-specific CMake, Rust, generators or headers are optional environment additions. [Native Image prerequisites][S08].

### 2.4 Planned execution categories

This is a planning matrix. A cell becomes supported only after its acceptance tests pass.

| Host | Linux x64 | Linux ARM64 | Windows x64 | macOS ARM64 |
| --- | --- | --- | --- | --- |
| Linux AMD64 | [TCG and KVM](verification.md#linux-guest-accelerators) | [TCG](verification.md#linux-arm64-guest-builds) | KVM candidate | Reims/TCG experimental candidate |
| Apple Silicon macOS | TCG candidate | HVF candidate | TCG candidate | Reims/Ambrosia/HVF candidate |
| Linux ARM64, additional host package | TCG candidate | KVM candidate | TCG candidate | Reims/Ambrosia/KVM experimental candidate |

KVM and HVF paths require the applicable host capabilities. Cross-architecture cells remain CPU-emulated; FFM changes the integration boundary, not that execution cost. Backend/device requirements and applicable OS installation conditions remain profile prerequisites. [QEMU accelerators][S09], [Reims project][S10].

## 3. Architecture

~~~mermaid
flowchart TD
    P["Gradle application plugin"] --> C["Build coordinator"]
    C --> I["Image builder and cache"]
    C --> W["One Java worker per VM"]
    I --> N["Image utilities through FFM"]
    W --> Q["Shared QEMU through FFM"]
    I --> D["Immutable toolchain image"]
    D --> V["Writable guest instance"]
    Q --> V
    V --> A["Guest agent"]
    C <-->|"Job protocol"| A
    A --> G["Project Gradle Wrapper"]
    G --> O["Target outputs and reports"]
    O --> K["Bundle inspection and packaging"]
~~~

### 3.1 Module boundaries

These are logical boundaries. Several may begin as internal packages; do not publish a separate artifact for every internal component.

| Module | Responsibility |
| --- | --- |
| goldberry-gradle-plugin | Public DSL, conventions, task registration, Gradle configurations and task integration |
| goldberry-build-model | Versioned records for targets, recipes, workspaces, native inputs, jobs and results |
| goldberry-build-coordinator | Job planning, environment acquisition, sessions, transfer, orchestration and collection |
| goldberry-image-builder | OS recipes, downloads, configuration media, provisioning state and environment manifests |
| goldberry-vm-worker | Dedicated Java process that owns one VM and communicates with the coordinator |
| goldberry-vm-ffm | Native bindings and adapter lifecycle; not loaded into the Gradle daemon |
| goldberry-native-adapter | Versioned C interfaces over QEMU and image operations; Rust C ABI for restore |
| goldberry-guest-agent | Guest workspace, process execution, logs, progress, cancellation and artifact transport |
| goldberry-native-resolution | Target variants, files/modules/guest sources and normalized native plans |
| goldberry-native-inspection | ELF/PE/Mach-O metadata and dependency findings |
| goldberry-packaging | Distribution layout, runtime descriptors, reports and archives |
| goldberry-native-runtime | Small application-side helper for logical native-library locations |
| goldberry-build-test-fixtures | Representative applications, native fixtures and protocol/backend test doubles |

Public artifacts should initially be limited to the plugin, the small application helper where needed, and platform runtime distributions. Model and coordinator code should not depend on Gradle Project, FFM MemorySegment or QEMU internal structs.

Enforce dependency direction: the application-side native-library helper may depend on the JDK and its small descriptor reader, but it must not pull the coordinator, QEMU, VM worker, image builder or build SDK into the application distribution. The plugin's host runtime and the application's native runtime files are separate artifact families. Test this with the published dependency graph and a distribution content assertion.

### 3.2 Backend ownership

The coordinator consumes a backend interface expressed in Goldberry model types. Gradle tasks must not call QEMU functions directly.

Suggested internal operations:

- Inspect host capabilities.
- Resolve or acquire a host runtime package.
- Prepare an environment.
- Allocate a writable instance.
- Start a session and wait for guest readiness.
- Execute a job and collect results.
- Stop, retain or dispose of the owned instance.

There are two different control planes:

- QMP and worker control manage the VM.
- The guest-agent protocol runs builds and transfers application data.

Keeping those channels separate avoids treating a booted guest as a ready build worker.

## 4. Public Gradle API

The following code describes the proposed plugin contract. It is not runnable against an existing published Goldberry plugin.

### 4.1 Standard application

~~~kotlin
plugins {
    id("dev.goldberry.application") version "<plugin-version>"
}

application {
    mainClass.set("com.acme.notes.Main")
}

dependencies {
    implementation(libs.goldberry)
}

graalvmNative {
    binaries {
        named("main") {
            imageName.set("notes")
        }
        named("test") {
            quickBuild.set(true)
        }
    }
}

goldberry {
    toolchain {
        graalvmVersion.set(libs.versions.graalvm)
    }
    targets {
        linuxX64()
        linuxArm64()
        windowsX64()
        macosArm64()
    }
    execution {
        emulation.set(EmulationPolicy.ALLOW)
    }
}
~~~

The catalog aliases above are application-owned examples. Require an exact resolved GraalVM release in the lock record.

### 4.2 Reuse existing Native Build Tools

Keep application.mainClass and graalvmNative authoritative for entry points, binary names, compiler flags and native-test options. Goldberry adds execution targets and packaging; it should not create a second complete Native Image settings model.

GraalVM Native Build Tools supplies `nativeCompile`, `nativeRun`, `nativeTestCompile` and `nativeTest`. Its explicit launcher selection must remain respected and validated. [Native Build Tools][S11].

The [compatibility fixture](../native/gradle-plugin/src/test/fixtures/native-tools/)
applies Native Build Tools before Goldberry in the application subproject.
Goldberry keeps the applied tasks and checks the reported version.
Other projects keep Goldberry's native compiler by default. The guest
launcher still needs to supply the tested plugin before Goldberry configures
an application that has no explicit Native Build Tools declaration. Never
replace a user's applied version or launcher silently.

### 4.3 Target identity

| Convenience method | Canonical ID |
| --- | --- |
| linuxX64() | linux-x64 |
| linuxArm64() | linux-arm64 |
| windowsX64() | windows-x64 |
| macosArm64() | macos-arm64 |

Each target references an environment profile containing OS baseline, libc/ABI when relevant, CPU baseline and backend requirements. Canonical target IDs are convenient selectors, not complete compatibility specifications.

Convenience methods should register a target once; subsequent changes should use named(targetId). This keeps duplicate registration errors explicit.

If no targets are declared, propose one current-platform target when that platform has a supported profile. If the host has no matching profile, require explicit configuration instead of guessing.

### 4.4 Runtime native libraries

~~~kotlin
goldberry {
    nativeLibraries {
        runtime("codec") {
            variants {
                linuxX64 {
                    from(layout.projectDirectory.dir("native/linux-x64/codec"))
                    entryFile.set("libcodec.so")
                }
                linuxArm64 {
                    from(layout.projectDirectory.dir("native/linux-arm64/codec"))
                    entryFile.set("libcodec.so")
                }
                windowsX64 {
                    from(layout.projectDirectory.dir("native/windows-x64/codec"))
                    entryFile.set("codec.dll")
                }
                macosArm64 {
                    from(layout.projectDirectory.dir("native/macos-arm64/codec"))
                    entryFile.set("libcodec.dylib")
                }
            }
        }
    }
}
~~~

Contract:

- The logical name identifies a runtime dependency used by the application.
- The selected variant supplies the primary library, supporting libraries and declared data.
- entryFile is relative to the normalized source root.
- The same resolved plan feeds JVM staging, guest tests and distribution packaging.
- A dependency variant does not enable a build target.
- A required library with a missing selected variant fails during planning.
- Runtime declarations do not imply static linking or generate arbitrary FFM bindings.

Allow an explicit target restriction for platform-specific dependencies. Finalize its exact DSL spelling in the API spike; do not infer optionality from missing variants.

### 4.5 Repository source

Within a variant:

~~~kotlin
linuxX64 {
    fromModule("com.acme:codec-native:2.4.1:linux-x64@zip") {
        include("lib/**")
        stripPrefix("lib/")
    }
    entryFile.set("libcodec.so")
}
~~~

Coordinates are illustrative. Resolve through normal project repositories, dependency verification and locking. Support variant-aware published modules after the explicit artifact path works; require authoritative layout metadata rather than guessing a JAR's contents.

### 4.6 Guest-produced native source

~~~kotlin
linuxX64 {
    fromGuestTask(":codec:installNative") {
        include("lib/**")
        stripPrefix("lib/")
    }
    entryFile.set("libcodec.so")
}
~~~

This records a task path and selection against declared outputs. It is not a host TaskProvider or builtBy dependency. Resolve and wire it only during guest build evaluation.

For v1, the producer must expose one declared output directory, or one declared output file normalized to its basename. Include and stripPrefix paths are relative to that root. Reject multiple or overlapping output roots; a future explicit root selector can extend this without changing the relative-path contract.

### 4.7 Environment and execution options

~~~kotlin
goldberry {
    execution {
        mode.set(ExecutionMode.VM)
        emulation.set(EmulationPolicy.ALLOW)
        maxParallelTargets.set(1)
        vm {
            cpus.set(4)
            memoryGiB.set(8)
        }
        keepFailedVm.set(true)
    }

    targets {
        named("linux-x64") {
            environment {
                recipe.set("ubuntu-24.04")
                packages.addAll("cmake", "ninja-build", "pkg-config")
                setupScript.set(file("build-support/linux-setup.sh"))
            }
        }
        named("windows-x64") {
            execution {
                vm {
                    memoryGiB.set(12)
                }
            }
        }
    }
}
~~~

Recipe names and resource sizes are examples. Recipes must define package-manager semantics and record selected package identities. Setup scripts and their declared inputs are part of environment identity.

Defaults:

| Setting | Proposed default |
| --- | --- |
| Execution mode | Managed local VM |
| Cross-architecture emulation | Explicit allowance required |
| Maximum concurrent target builds | One |
| CPU and memory allocation | Host-bounded automatic policy |
| Failed instance retention | Off |
| Native Image tests | On when configured/supported by the project |
| Guest JVM tests | Off; explicit opt-in |
| Packaged smoke test | No implicit application arguments; explicit configuration |
| Distribution | Directory; ZIP when requested |

A HOST execution mode may follow after VM behavior is stable. It must require a matching host/target and a validated toolchain, with no silent fallback from failed VM execution.

### 4.8 Tests and distribution

~~~kotlin
goldberry {
    tests {
        jvm.set(false)
        native.set(true)
        smoke {
            args.add("--smoke-test")
            expectedExitCode.set(0)
        }
    }
    distribution {
        formats.set(
            setOf(DistributionFormat.DIRECTORY, DistributionFormat.ZIP)
        )
        verifyNativeDependencies.set(true)
    }
}
~~~

The application implements its own smoke-test behavior. Rendering test suites must declare their display/backend requirements; successful compilation is not a graphics qualification result.

### 4.9 Merge and evaluation rules

Freeze these semantics in API tests:

1. Common settings establish conventions.
2. Target scalar settings override those conventions.
3. Document additive collections and explicit replacement operations.
4. Select variants using target identity, not the coordinator host.
5. Use Gradle providers for late-bound values.
6. Configuration must not download, unpack, boot or inspect mutable guest state.
7. Normalize and freeze a serializable declared execution specification before dispatch. Guest-produced file digests are materialized later.
8. Missing variants, conflicting sources and invalid paths should fail before expensive work.
9. Raw QEMU arguments stay in an advanced/internal backend boundary, not ordinary application configuration.

## 5. Gradle task model and execution lifecycle

### 5.1 Public tasks

The doctor, engine resolver and both Linux preparation and build tasks are
available in development. Linux x64 defaults to running `test`, assembling
the JVM or native distribution and checking the launcher. ARM64 requires
the application's own task and workspace.

| Task | Responsibility |
| --- | --- |
| goldberryDoctor | Inspect capabilities and explain selected profiles, cache state and missing inputs |
| goldberryResolveGuestEngine | Install and verify the pinned host worker without starting a VM |
| goldberryPrepareLinuxX64 | Provision or reuse the Ubuntu disk for a Linux x64 build |
| goldberryPrepareLinuxArm64 | Provision or reuse a separate ARM64 disk and kernel |
| goldberryPrepareImages | Prepare the environments for selected targets |
| goldberryAssembleLinuxX64 | Compile and package the Linux x64 application |
| goldberryTestLinuxX64 | Run selected JVM/native/packaged tests for Linux x64 |
| goldberryBuildLinuxX64 | Assemble and test Linux x64 |
| goldberryBuildLinuxArm64 | Run a custom build and inspect its ARM64 distribution |
| goldberryRunLinuxX64 | Launch the application inside that guest |
| goldberryAssemble | Assemble all selected targets |
| goldberryTest | Test all selected targets |
| goldberryBuild | Assemble and test all selected targets |

Generate equivalent target-specific tasks for the other targets. Preserve ordinary run, test and Native Build Tools task behavior. Standard build may opt in through a normal dependsOn relationship.

For ordinary host run, test, nativeRun and related local tasks, resolve a current-host native staging context independently of the enabled guest matrix. Declaring only Windows guest builds on a Linux host must not make local run select Windows libraries. A missing or incompatible host variant produces a targeted diagnostic and suggests an explicit guest task; it must not launch a VM implicitly or enable another matrix target.

Prototype the aggregate option --targets=linux-x64,windows-x64 in Phase 0. The selected targets must influence task dependencies before task execution; do not mutate the task graph from an action. If this cannot satisfy configuration-cache semantics cleanly, retain explicit target tasks and add a provider-backed project property until a correct option implementation exists.

### 5.2 Internal pipeline

1. Normalize target and environment profile.
2. Resolve prebuilt native inputs.
3. Snapshot the required Gradle workspace and input roots.
4. Acquire the environment and host runtime.
5. Allocate and start a target session.
6. Materialize workspace and guest execution context.
7. Execute guest producer tasks, application compilation and selected tests.
8. Plan, assemble and inspect the distribution.
9. Execute the packaged smoke test when requested.
10. Return artifacts, reports, manifests and diagnostics.
11. Stop or retain the owned instance and release its leases.

The same target session may serve assembly and tests within one Gradle invocation. Mutations of one guest workspace must be serialized. A packaged smoke test depends explicitly on package assembly.

Dispatch uses a declared native plan containing resolved prebuilt inputs and pending producer references. After guest producers run, materialize a second plan with actual normalized files and digests before native staging, compilation consumers or packaging use those outputs.

### 5.3 Gradle integration rules

- Register tasks lazily.
- Use managed Property, ListProperty, SetProperty, DirectoryProperty and RegularFileProperty values.
- Use target-specific resolvable, non-consumable configurations for native artifacts.
- Use artifact transforms or tracked extraction tasks for archive normalization.
- Use a Build Service for resource limits, session leases and coordinator lifetime.
- The service must not retain Project objects or non-serializable configuration closures.
- Give separate tasks disjoint output directories; shared sessions do not justify overlapping outputs.
- VM provisioning and orchestration are not build-cacheable by default. Enable stronger caching only after complete input identity is demonstrated.

### 5.4 Guest execution mode

Pass a private, versioned execution-context file to the guest build. It contains:

- Job ID, target identity and profile digest.
- Application project path, for example :app.
- Workspace-root mappings.
- Managed toolchain locations in guest-native paths.
- Declared native dependency plan, including pending guest producer references.
- Requested operation and owned output directories.
- Protocol/schema version and an explicit guest-mode marker.

Guest mode must validate the actual OS/architecture, configure native staging and use the local toolchain. It must not dispatch another matrix or prepare another VM.

Invoke the project's Wrapper and application tasks, such as :app:nativeCompile or :app:nativeTest. Existing project scripts and third-party plugins are evaluated inside the guest, so their OS-sensitive dependency selection uses the guest platform.

### 5.5 Wrapper and toolchain policy

The project Wrapper remains the source of the Gradle version. Cache its verified distribution separately from guest daemon state. [Gradle Wrapper][S12].

An explicitly selected project toolchain that conflicts with the managed profile should produce a diagnostic showing the project selection and the profile selection. Do not rewrite user build logic or substitute another native-image installation silently.

## 6. Workspace snapshot and artifact transport

### 6.1 Required inputs

Stage the complete relevant build:

- Settings and project scripts.
- Wrapper scripts, JAR and properties.
- Version catalogs, dependency locks and verification metadata.
- buildSrc and convention plugins.
- Included/composite builds.
- Source files and resources, including Goldberry KDL/CSS.
- Declared local native artifacts and native source trees.
- Explicit external file inputs and version-control metadata when required.

Identify real Gradle output directories and execution state for exclusion. Avoid a blanket rule that would remove a legitimate source directory merely because it is named build.

### 6.2 Workspace manifest

Represent a workspace as named roots and content entries:

~~~json
{
  "schemaVersion": 1,
  "snapshotId": "sha256:<digest>",
  "roots": [
    {"id": "main", "guestLocation": "workspace/main"},
    {"id": "shared-build", "guestLocation": "workspace/shared-build"}
  ],
  "entries": [
    {
      "root": "main",
      "path": "gradlew",
      "kind": "file",
      "digest": "sha256:<digest>",
      "executable": true
    }
  ]
}
~~~

This schema is illustrative. Include file size and symlink metadata in the implemented form. Transfer changed content by digest, with bounded chunks and verification after materialization.

### 6.3 Cross-platform path rules

- Preserve relative multi-project and included-build relationships.
- Model external inputs as explicit roots instead of copying an entire home directory.
- Do not carry host absolute paths into manifests consumed by the application.
- Detect case collisions before staging to a case-insensitive guest.
- Define support for symlinks and executable bits per guest filesystem.
- Reject unsupported links or path escapes with the source declaration in the diagnostic.
- Treat Git worktrees and versioning plugins explicitly; a .git file can reference data outside the project root.
- Diagnose hard-coded host paths in user build logic where observed; do not silently rewrite arbitrary scripts.

The initial implementation can offer an advanced workspace mapping for external roots. Its final DSL should be fixed only after composite-build fixtures demonstrate the requirement.

### 6.4 Artifact collection

Collect only declared/owned outputs and reports. Each artifact entry should include job, target, relative path, type, size and digest. Publish target outputs atomically after successful collection.

Do not overwrite another target's build/native directory. Use build/goldberry/<target>/app, archives, test-results and reports on the host.

## 7. Native engine and FFM implementation

### 7.1 Shared-QEMU feasibility work

The [pinned sources and port](../native/guest-engine/README.md) produce
private shared libraries on Linux x64. A [JDK 25 probe](../native/guest-engine/probe/README.md)
exercises a disposable process per invocation. A
[private adapter](../native/guest-engine/README.md#private-worker-abi)
checks the version and capabilities before entering the selected tool.
[Results and open checks](verification.md#guest-worker-control)

The packaged worker [boots Ambrosia](../native/guest-engine/probe/README.md#boot-ambrosia)
on VMApple. The macOS 27.3 guest reached its first reset and completed
restore finalization on Linux x64. Keep the empty-media check, the
[macOS guest under TCG](verification.md#macos-first-boot-under-tcg)
and the [signed Apple Silicon worker under HVF](verification.md#ambrosia-firmware-and-macos-restore)
as distinct results. Only a real reset followed by successful finalization
qualifies first boot.

1. Pin exact Reims and UTM source revisions.
2. Identify and isolate UTM shared-library build, visibility and initialization changes.
3. Port those changes to the chosen Reims tree.
4. Build the required x86-64 and AArch64 guest engines for each qualified host package.
5. Add a small Goldberry-owned C ABI.
6. Run a real guest from a Java FFM worker.
7. Validate native shutdown, fresh-process restart and parallel independent workers.
8. Boot the selected Ambrosia macOS profile with the combined engine.

Successful Linux boot does not prove the macOS machine still works after the merge. Use actual guest boot tests at both gates.

Keep QEMU patches in a reproducible patch series or dedicated fork, with upstream source identities and a documented rebase procedure. Do not expose QEMU internal APIs as the public Java contract.

### 7.2 One process per VM

The Gradle daemon must never host the QEMU engine. Each VM belongs to a dedicated worker process, which loads one selected guest engine.

Treat native exit, fatal error or VM restart as a worker-lifecycle event. A restart allocates a fresh worker. Multiple VMs run in separate workers.

The adapter must preserve QEMU initialization, lock/thread ownership and platform main-loop requirements. This is more than changing the linker output type.

### 7.3 C ABI design

The [v1 worker decision](snapshot/adr/0817-worker-control-stays-outside-the-engine.md)
keeps the native surface small. The worker retains all allocations,
validates the version and required bits and submits one bounded argument
vector. The caller and callee use the same platform thread.

~~~c
uint32_t gb_engine_abi_version(void);
uint32_t gb_engine_capabilities(void);
int32_t gb_engine_run(int32_t argc, char **argv);
~~~

The adapter blocks and may exit. The supervisor owns control and diagnostics
through process pipes. A future native control API would need explicit
thread safety, lifetime, queue and recovery rules.

### 7.4 Worker protocol

The [GBW/1 probe](../native/guest-engine/probe/README.md#control-one-test-guest)
checks capabilities, start, readiness, liveness, graceful stop, cancellation,
failure and exit for fixed payloads. It carries the job ID, sequence
number, protocol version and native ABI version. The
[Linux application job](verification.md#linux-guest-application-job) uses
a separate agent protocol. General OS lifecycle and build progress remain open.

Use structured failures such as:

- RUNTIME_PACKAGE_INCOMPATIBLE
- ACCELERATOR_UNAVAILABLE
- NATIVE_ENGINE_START_FAILED
- GUEST_BOOT_TIMEOUT
- NATIVE_WORKER_EXITED
- CANCELLED

Retain raw backend error detail in diagnostics while presenting the stage and target clearly in Gradle.

### 7.5 macOS packaging

The [packaged worker](../native/guest-engine/probe/README.md#package-the-worker)
starts a new copy of the same JDK 25 app for each VM. Its macOS launcher
needs the hypervisor entitlement to run through Apple's Hypervisor framework
(HVF). The hardware check requests HVF explicitly and fails if unavailable.
The software mode uses QEMU's Tiny Code Generator (TCG) for both guest
architectures. [Hypervisor entitlement][S13] · [Apple signing guidance][S14] ·
[Verification](verification.md#packaged-guest-worker)

Validate the shipped package on a clean machine. Include native dependency loading and any JIT-related signing requirements in that validation. Do not treat a successful unsigned/development launch as proof of distribution readiness.

## 8. Disk, configuration-media and restore utilities

### 8.1 Disk operations

Start with UTM's shared qemu-img build behind a Goldberry operation interface. Because the tool code has command-oriented global state and may exit, use a short-lived image-operation worker initially.

Required operations:

- Inspect format, virtual size and backing relationship.
- Create an empty disk.
- Convert an approved source format.
- Create writable instance state from an immutable base.
- Validate ownership before mutation or deletion.

QEMU documents the disk-image operations and backing-image behavior this design uses. [qemu-img][S15].

Do not start with a general public block-storage SDK. Add resize or compaction when a product workflow needs it.

### 8.2 Disk and sidecar invariants

- Mutating operations require exclusive ownership and a stopped VM.
- A READY base is immutable.
- New outputs are written to temporary locations and published atomically.
- Incomplete preparation never becomes a ready image.
- Overlays retain an explicit stable base reference and digest.
- Eviction must account for active leases and dependent overlays.
- Firmware variables, TPM data, macOS auxiliary state and other writable sidecars are part of instance ownership.
- Clone identity/state according to the OS profile; do not assume every sidecar can be blindly shared or reset.

Memory snapshots are deferred. Start with disk-backed images and controlled guest startup.

### 8.3 Configuration media with libarchive

Implement a small FFM binding to the ISO9660 writer:

- Linux: CIDATA volume with user-data and meta-data.
- Windows: answer-file media with root-level Autounattend.xml and provisioning payload.

Java generates the contents; libarchive produces the media. Validate the files and labels independently, then verify that a real guest consumes them. [libarchive ISO support][S16], [NoCloud][S17], [Windows answer-file media][S18].

### 8.4 Restore wrapper

Wrap reims-restore as a Rust cdylib with a C ABI exposing start, status/events, cancellation, result retrieval and finalization.

Keep PathBuf, Rust closures, AtomicBool and Rust errors inside the wrapper. Translate errors into owned C-compatible records, and prevent panics from unwinding across the FFM boundary.

The Java image builder should drive a persistent restore state machine. It should not infer success from the existence of a disk file alone.

## 9. Image recipes and provisioning

### 9.1 Recipe contract

An image recipe should declare:

- Recipe ID, schema revision and compatibility revision.
- Guest OS/edition/architecture and ABI baseline.
- Source-media acquisition and verification policy.
- Required machine/device/firmware profile.
- Disk layout and writable sidecar ownership rules.
- GraalVM distribution/version/checksum.
- Compiler/SDK requirements and supported installer identities.
- Guest-agent version and bootstrap mechanism.
- Optional environment packages/scripts and their input digests.
- Validation actions and readiness criteria.
- Resumable stages and stages that require starting over.

Distinguish declared input identity from byte-for-byte reproducibility. Personalized OS restores and package repositories may prevent identical disk bytes even when the declared configuration is equivalent.

### 9.2 Linux AMD64 and ARM64

The [Linux x64 disk recipe](../native/guest-engine/probe/README.md#prepare-a-linux-x64-cloud-image)
uses a pinned Ubuntu Minimal base, a NoCloud CD and a read-only archive
of the local GraalVM, compiler, agent and Wrapper distribution. The
[initramfs probe](../native/guest-engine/probe/README.md#build-a-native-linux-counter)
still checks the toolchain independently. In both cases the agent receives
application sources after boot. [Verification](verification.md#linux-x64-cloud-image)

The [ARM64 counter](../native/guest-engine/probe/README.md#build-the-counter-for-linux-arm64)
uses the matching Ubuntu kernel and ARM64 compiler packages. Its job
selects the `virt` machine with TCG and communicates the boot UUID via the
kernel command line. The host checks the agent's target before transfer.

Preferred recipe:

1. Acquire a pinned architecture-specific cloud image.
2. Verify the source.
3. Allocate writable state and create the NoCloud seed.
4. Boot the selected QEMU profile.
5. Install pinned GraalVM and Native Image prerequisites.
6. Install the guest agent and environment additions.
7. Build and execute a small native validation program.
8. Shut down and publish the ready environment.

Use independent records for both architectures and record the libc baseline. An installer-ISO/autoinstall strategy can follow behind the same image contract.

### 9.3 Windows AMD64

Use original installation media plus an empty disk and a generated answer-file ISO.

Work items:

- Select edition and supported installation inputs.
- Configure UEFI and the selected virtual devices.
- Provide boot/storage/network drivers required by that profile.
- Integrate a software TPM backend for the Windows 11 profile.
- Automate installation and supported account/agent provisioning.
- Install GraalVM, MSVC and Windows SDK.
- Validate actual compilation, guest command execution and native-library loading.
- Shut down and register disk plus TPM/firmware state.

libtpms supplies TPM functionality; QEMU expects a compatible emulator backend. Loading the library alone does not complete the control integration. Qualify an embedded swtpm-compatible approach before promising the Windows recipe. [QEMU TPM backend][S19], [libtpms][S20].

Optional wimlib integration can be added when offline WIM/ESD customization is required. The initial recipe should let Windows Setup handle installation and boot configuration.

### 9.4 macOS ARM64

The private [restore rehearsal](../native/guest-engine/probe/README.md#create-a-macos-vm)
uses the pinned CLI to prepare a new VM and obtain its identity.
Disk preparation can stop before first boot. Use a private copy with
the packaged worker for first boot and Data volume finalization. Select
TCG or HVF explicitly. The combined restore and boot path requires HVF.
The CLI exercises the upstream restore contract ahead of the C ABI in
Phase 6. A [second boot](verification.md#macos-second-boot-under-tcg)
checks an independent copy of the finalized VM. Account setup remains open.

For a prebuilt macOS image, the [doctor](snapshot/goldberry-gradle-plugin.md#check-a-prebuilt-macos-image)
checks the local directory supplied by `-Pgoldberry.macos.image=<dir>`.
Missing inputs trigger a warning about download size, personalization
and licensing. The local directory stays outside the portable plan.
Neither a successful metadata check nor a prepared disk makes a guest
ready to build applications.

Keep distinct:

- Restore library: prepares disks and restore metadata.
- Ambrosia: boot environment.
- QEMU/device profile: executes the guest.
- Account/agent provisioning: creates a usable build worker.

Required stages:

1. Acquire and verify the selected IPSW.
2. Run restore through the C ABI.
3. Preserve returned OS/build and personalization state.
4. Perform the required first boot/reset.
5. Stop at the correct boundary and finalize restore state.
6. Complete account/agent bootstrap.
7. Install GraalVM, Xcode command-line tools and optional additions.
8. Validate a native application and library fixture.
9. Publish the ready environment.

Two separately labelled milestones are necessary:

- **Guided macOS preparation:** a resumable one-time setup step followed by automated provisioning.
- **Unattended macOS preparation:** separately implemented and validated account/agent bootstrap.

Do not mark unattended preparation complete when the guest reaches Setup Assistant. If unattended preparation is required for the first public release, the second milestone remains a release blocker.

Restoration may involve vendor services and personalization. Record acquisition versus restore network needs so offline diagnostics are accurate.

### 9.5 Persistent image states

~~~mermaid
stateDiagram-v2
    [*] --> Absent
    Absent --> Acquiring
    Acquiring --> Installing
    Installing --> Bootstrapping
    Bootstrapping --> NeedsUserSetup
    NeedsUserSetup --> Provisioning
    Bootstrapping --> Provisioning
    Provisioning --> Validating
    Validating --> Ready
    Acquiring --> Failed
    Installing --> Failed
    Bootstrapping --> Failed
    Provisioning --> Failed
    Validating --> Failed
    Acquiring --> Cancelled
    Installing --> Cancelled
    Provisioning --> Cancelled
~~~

Use a restore-specific substate for macOS inside Installing/Bootstrapping. Record the last safe checkpoint and the reason for failure/cancellation. Resume only when the recipe declares that checkpoint reusable.

Ready means the agent and toolchain validation passed, not merely that the OS booted.

## 10. Guest agent and job protocol

### 10.1 Responsibilities

The guest agent owns:

- Workspace materialization and digest verification.
- Launching the project Wrapper with argument arrays.
- Per-job environment and working directory.
- Process stdout/stderr streaming.
- Exit status and cancellation.
- Artifact and test-report enumeration.
- Readiness and capability reporting.

Keep shell execution explicit for declared setup scripts. Normal build commands should not be assembled through unquoted shell interpolation.

### 10.2 Transport

The [Linux probe](../native/guest-engine/probe/README.md#run-an-offline-linux-application-job)
uses a private virtio serial port with a per-boot identifier and a single
ordered job. It needs no guest network. Additional OS drivers and reusable
sessions remain unqualified. [Agent decision](snapshot/adr/0818-a-guest-build-uses-a-private-agent-channel.md)

Use a local, job-scoped transport that works with all profiles. A forwarded local TCP channel is an initial implementation candidate; virtio/vsock can be a later backend optimization.

The coordinator should authenticate the intended guest session using a per-instance value generated at allocation. Keep the listener scoped to the local workflow. Do not require an external service.

The first implementation should use explicit workspace/file transfer rather than rely on a shared-filesystem device being available in every guest. Qualify networking, driver and firewall setup as part of each OS recipe. Before the Java agent is installed, installer progress can use profile-specific console/log channels and coarse stage events; agent readiness is a later, explicit boundary.

Apply backpressure to logs and file transfers. Large build output must not grow an unbounded in-memory queue. Store full logs in the job diagnostics and stream bounded chunks to Gradle.

### 10.3 Versioned job model

~~~json
{
  "schemaVersion": 1,
  "jobId": "<id>",
  "target": "linux-x64",
  "operation": "assemble",
  "applicationProject": ":app",
  "environmentId": "sha256:<digest>",
  "workspaceSnapshotId": "sha256:<digest>",
  "declaredNativePlanId": "sha256:<digest>",
  "gradle": {
    "wrapperIdentity": "sha256:<digest>",
    "tasks": [":app:nativeCompile"],
    "arguments": ["--stacktrace"]
  }
}
~~~

Actual guest-internal staging/package tasks may be added by the plugin. Their names are implementation details.

The declared plan digest is not a claim about files that a guest producer has not built yet. Return a separate materializedNativePlanId after producers complete, and use that identity for packaging provenance and relevant runtime/test inputs.

Define records for:

- BuildRequest and CapabilityReport.
- StageStarted/StageFinished.
- CommandStarted/LogChunk/CommandFinished.
- ArtifactManifest and TestResultManifest.
- BuildFailure and CancellationResult.

Messages carry job/target IDs, sequence numbers, stage and timestamps. Use guest-relative paths or explicit root IDs instead of host paths.

### 10.4 Cancellation and recovery

Cancellation should first request orderly termination of the guest build, then stop the VM after a bounded grace period if necessary. Preserve stage and exit information.

Host worker termination, lost guest connectivity and compiler failure need different outcomes. Retain an instance only when configured; retained instances still need leases, identity and an explicit disposal command.

Repository credentials needed by the guest should be passed explicitly for the job. They must not be baked into reusable images or emitted into manifests and command logs. This is part of correct environment reuse, not a separate account-management product.

## 11. Native dependency implementation

### 11.1 Resolve one authoritative native plan

Use this pipeline:

1. Declare logical dependencies.
2. Select variants for the target profile.
3. Resolve source artifacts or record guest producers.
4. Materialize and normalize relative paths.
5. Inspect binary metadata.
6. Build the dependency and layout plan.
7. Stage the same plan for execution and packaging.

Keep these concepts distinct:

| Input | Behavior |
| --- | --- |
| Java dependency | Ordinary Gradle classpath/module resolution |
| Runtime native library | Stage for execution and include in the application bundle |
| Link input | Feed an explicitly configured native link integration |
| Environment package | Install in the build environment |
| FFM metadata | Describe Java/native call shapes and runtime access to Native Image |

Prioritize runtime shared libraries in v1. Existing project and Native Image configuration can express advanced linking; do not expose a partially defined link DSL that suggests a static archive behaves like a loadable shared library.

### 11.2 Data model

Suggested immutable internal records:

- NativeLibraryId: logical name and optional target restriction.
- NativeVariantKey: target ID plus profile/ABI constraints.
- NativeSource: local files, repository artifact or guest task reference.
- NativeSelection: includes, exclusions and prefix mapping.
- NativeFile: relative path, digest, mode, file type and optional link target.
- NativeEntry: primary file and declared data.
- NativeInspection: format, architecture, dependencies and compatibility evidence.
- NativeLayoutPlan: destination paths and loader policy.
- DeclaredNativePlan: selected source identities, producer paths, output selections and known inputs before dispatch.
- MaterializedNativePlan: actual normalized entries, file digests, inspection, provenance and final plan digest.

Do not store Gradle Task, Project or FileCollection objects in the serialized model.

### 11.3 Local files and directories

- Resolve relative paths against the declaring project.
- Register source files as tracked staging/packaging inputs.
- Preserve internal directory structure and valid relative symlinks.
- Validate entryFile after source normalization.
- Preserve the required library aliases, such as SONAME-compatible Linux names.
- Reject ambiguous mappings and destination collisions.
- Do not silently choose the last file when two sources target the same path.

Identical content may be deduplicated internally, but the final bundle still needs every loader-visible filename required by the plan.

### 11.4 Repository artifacts

Create target-specific configurations with standard native OS/architecture attributes where possible. Add Goldberry-specific layout or ABI attributes only when required. Gradle's attribute matching is the foundation; Goldberry supplies the native artifact contract. [Gradle attributes][S22].

Implement in this order:

1. Explicit classifier artifact.
2. Declared archive selection/prefix mapping.
3. Published native layout metadata.
4. Variant-aware module selection without explicit classifier.

Preserve artifact coordinates, selected variant and digests in the provenance report. Do not add a separate repository credential mechanism when Gradle already owns that configuration.

### 11.5 Guest producer tasks

For fromGuestTask:

1. Record the absolute Gradle task path and output selection.
2. Stage the source/build logic that defines it.
3. Resolve the task during guest evaluation.
4. Wire it into the guest native-staging task.
5. Execute it before a consumer that needs the runtime files.
6. Read declared output files/directories.
7. Normalize and inspect those outputs.
8. Feed the resulting native plan directly to guest compilation/tests/packaging.

The v1 output root is exactly one declared output directory, or one declared file exposed by basename. Apply selection paths relative to that root. Reject multiple, mixed or overlapping roots until an explicit root-selector API is implemented.

Do not infer output files from command logs. Reject a producer with no suitable declared outputs. Emit the materialized plan identity only after the selected files exist and their digests and entry file have been validated.

The host should never depend on the producer task merely because its name appears in the native declaration. Test this with a host marker that must remain absent.

### 11.6 Goldberry module publishing

Define a native artifact metadata contract for official Goldberry modules:

- Supported target/profile constraints.
- Entry library and supporting files.
- Runtime data.
- Java binding dependency and standard Native Image metadata.
- Library version/ABI identity.
- Distribution notices where required.

The app plugin consumes published Goldberry artifacts. Updating Goldberry's artifact metadata is a separate repository integration task; it does not make application builds rebuild the framework.

## 12. Runtime descriptors and application loading

### 12.1 Two manifests

Use two outputs:

1. **Runtime descriptor:** stable logical names, target identity, entry paths and runtime data paths.
2. **Provenance/inspection report:** artifact origins, hashes, compiler/profile identity, discovered dependencies and final executable digest.

This avoids a circular executable hash and prevents irrelevant report changes from forcing native recompilation.

The [local staging implementation](verification.md#native-library-descriptors)
uses a UTF-8 file named `goldberry-native-libraries.tsv`. The first row
contains `goldberry-native-libraries`, schema version `1` and the target
ID. Each subsequent row has a logical name, the relative entry path
and any remaining files in path order. Tabs separate the fields. The
filename rules exclude tabs and line breaks. The file sits beside the
executable and carries no absolute paths or compile-time digests.

The following JSON illustrates the planned distinction between
supporting libraries and runtime data for richer sources.

~~~json
{
  "schemaVersion": 1,
  "target": "linux-x64",
  "libraries": {
    "codec": {
      "entry": "lib/libcodec.so.2",
      "files": [
        "lib/libcodec.so",
        "lib/libcodec.so.2",
        "lib/libcodec.so.2.4",
        "lib/libcodec-utils.so.1"
      ],
      "data": ["share/codec/models.bin"]
    }
  }
}
~~~

If embedded as an application resource, the descriptor must be generated by a declared guest resource task before Native Image compilation. Keep runtime paths stable where possible. Changing an external library's bytes should not automatically recompile the Java executable unless the actual build inputs require it.

### 12.2 Runtime helper

Retain the accepted low-level API:

~~~java
Path library = GoldberryNativeLibraries.path("codec");
SymbolLookup symbols = SymbolLookup.libraryLookup(library, arena);
~~~

The helper must:

- Select the current target descriptor.
- Resolve paths relative to a known staging/distribution root.
- Return an absolute entry path.
- Reject missing or incompatible descriptors.
- Avoid dependence on the current working directory.
- Preserve the caller's arena ownership and library lifetime.

FFM supports library lookup by Path, but finding the primary file does not by itself establish every supporting library's search behavior. [SymbolLookup][S23].

Plan a higher-level open(name, arena) convenience only after the platform loader contract is validated. It can centralize supported loader preparation and diagnostics; it must not promise that arbitrary dependency graphs load automatically.

### 12.3 Execution contexts

| Context | How the runtime root is supplied |
| --- | --- |
| JVM development | Goldberry's Gradle launch integration supplies the current-host staging root, independently of enabled guest targets |
| Guest JVM tests | Test launcher supplies the staged plan and loader environment |
| Native tests | Test executable is staged with its required runtime files |
| Packaged application | Root is anchored to the executable/distribution location |

Do not use a global developer-machine library directory as the contract. A moved distribution must continue to resolve the same logical names.

The host context follows the same variant and compatibility checks as a guest context. Host staging does not silently provision a guest or override the host Native Build Tools toolchain.

### 12.4 FFM and Native Image integration

Goldberry and third-party binding artifacts should supply standard metadata when possible. Application-specific calls still require appropriate foreign-call descriptors and native-access settings. Native Image's documented FFM configuration remains authoritative. [GraalVM FFM][S21].

The plugin should:

- Preserve project-provided metadata.
- Supply Goldberry conventions for its own bindings/resources.
- Keep build-time native handles from becoming persisted runtime state.
- Produce actionable errors when the build or test reports missing foreign-call support.
- Avoid attempting to infer Java FunctionDescriptor definitions from a binary alone.

Acceptance fixtures must perform actual downcalls and at least one upcall. Merely loading a library is not enough to validate the complete binding path.

## 13. Platform packaging and inspection

### 13.1 Inspection implementation strategy

Define a bounded metadata inspection interface before selecting or implementing parsers.

The result should include format, architecture, dependency names, loader paths, minimum-platform evidence and a list of unsupported/unparsed features. Unknown metadata should be reported as unknown rather than treated as compatible.

A small Java metadata parser or a suitably licensed reusable parser can implement this interface. Evaluate that choice in Phase 0. Cross-check fixture results with guest tools during development; do not require extra inspection executables on end-user hosts.

### 13.2 Linux

Inspect:

- ELF class, machine and binary type.
- DT_NEEDED, SONAME and runtime path entries.
- Discoverable GLIBC/GLIBCXX/CXXABI version requirements.
- Required symlink/alias names.

The [Linux x64 implementation](snapshot/goldberry-gradle-plugin.md#check-linux-library-dependencies)
keeps the declared paths beside a native executable. JVM distributions
put that same tree in `goldberry-native-libraries/`. A Java reader
uses program headers so stripped files need no section table. See
[ADR-0824](snapshot/adr/0824-linux-guest-builds-check-the-staged-and-returned-elf-files.md)
for the system baseline and loader policy.

Validate relative loader behavior for primary and supporting libraries. The Linux loader's RPATH/RUNPATH and origin-relative behavior provide the relevant mechanism; detecting headers alone does not prove compatibility. [Linux loader][S24].

Start with explicit glibc profiles. musl/static profiles are separate targets/profiles with their own toolchain and acceptance work.

### 13.3 Windows

Inspect:

- PE architecture and binary kind.
- Imports and delay-load imports.
- Application DLL names versus declared system/API-set dependencies.
- Conflicting basenames.
- Detectable development-only or missing redistributable dependencies.

Treat COFF static/import .lib files as link inputs, not runtime DLLs.

Initial native layout: executable and bundled application DLLs side by side, with namespaced data subdirectories.

JVM development/tests need separate handling because java.exe is outside that directory. Test a controlled child-process PATH containing the native staging directory and absolute primary lookup as the initial candidate. Validate it against each supported JDK/GraalVM combination. Do not assume AddDllDirectory alone changes every FFM load path.

Windows explicitly distinguishes loading a primary DLL by full path from searching its dependencies by name. [Windows loader][S25].

### 13.4 macOS

Inspect:

- Mach-O architecture slices.
- Dylib identity and dependent-library load commands.
- Runpaths and minimum-OS metadata.
- Signature presence.

Accept a universal library containing the required slice when the remaining checks pass.

Initial directory layout should define relative executable/library/data locations. Later .app packaging can map the same plan into the conventional application bundle directories.

Detect absolute development-machine paths and unresolved dylib references. Validate a relocatable runpath policy. [Apple runpath libraries][S26].

Do not rewrite signed binaries silently. Any later repair feature must operate on staged copies before final signing, with an explicit repair → nested signing → outer signing → verification → archive pipeline.

### 13.5 Distribution assembly

Use the same [native distribution plan](gradle-plugin-plan.md#native-distributions)
as host and hosted builds. Resolve inputs for the guest target. Keep link inputs
out of the runtime directory and collect the executable, required libraries,
data and notices together. The guest milestone covers the validated directory
and a ZIP made from it.

For ZIP:

- Preserve required file contents, names and executable metadata.
- Define and test symlink behavior with supported extraction paths.
- If an archive strategy materializes a relative library alias as a regular copy, make that normalization explicit and preserve the required filenames.
- Avoid paths that escape the distribution.
- Record reproducibility-sensitive metadata policies such as timestamps and ordering.

The MVP validates and reports loader/path problems. Automatic ELF/Mach-O rewriting and installer/signing conveniences remain separate features.

### 13.6 Clean-runtime verification

Use two levels:

1. Static inspection against bundled files and the declared OS baseline.
2. Execution from the final distribution layout.

A smoke test in a compiler VM can still find a library installed by an optional development package. Before advertising a release target as distributable, run the native bundle in a clean runtime profile without those optional build dependencies.

That runtime profile can share the base OS acquisition and a minimal control agent. It is a reusable validation environment, not an application-specific image rebuilt for each source change.

Dynamic plugin loading may not appear in import tables. Require explicit runtime declarations and tests that exercise those paths. Do not describe a static dependency scan as complete proof.

## 14. Cache identity, persistence and recovery

### 14.1 Separate cache layers

The [Linux counter](verification.md#linux-native-guest-counter) caches
the compiler image separately from the host worker and application.
The maintainer supplies the kernel and boot ROMs on each launch.

| Layer | Key inputs | Important exclusions |
| --- | --- | --- |
| Host runtime | Host OS/architecture, runtime release, package digest, ABI | User application sources |
| Base OS/profile | Source media, OS profile, device/firmware compatibility | Application dependencies |
| Toolchain environment | Base profile, GraalVM, compiler/SDK, agent, provisioning inputs | Application source tree |
| Workspace snapshot | Explicit roots and file digests | Host daemon/build outputs |
| Declared native plan | Selected sources, known artifact digests, guest producer paths and output selections | Guest-produced file bytes that do not exist yet |
| Materialized native plan | Actual normalized native files, their digests, extraction/layout and inspection results | Unrelated application files |
| Application build | Workspace, toolchain, materialized native inputs when consumed, Wrapper, relevant build settings | Mutable cache timestamps |
| Distribution | Executable, runtime files, layout and packaging options | Unrelated diagnostics |
| Test result | Test inputs, executable/bundle, execution profile and options | Unrelated target outputs |

Where a native library is only a runtime input, changing it should invalidate staging, packaging and relevant tests. Whether nativeCompile must rerun depends on the actual generated resources and task inputs; do not invent a universal rule that hides build-time use.

### 14.2 Environment manifest and lock data

Record:

- Declared profile and recipe revision.
- Source-media identity and verified checksum where available.
- OS edition/build and ABI baseline.
- GraalVM distribution/version/checksum.
- Compiler/SDK installer and resolved package identities.
- Provisioning scripts and declared input digests.
- Guest-agent protocol and build identity.
- Backend/machine/firmware compatibility revision.
- Owned disks, sidecars and validation outcome.

Separate a portable project lock from local personalization and machine identity. Do not publish user-specific restore identity as if it were a universal environment key.

### 14.3 Ownership, locks and eviction

- Acquire a per-environment creation lock.
- Use unique job/instance directories.
- Publish ready manifests only after validation and clean shutdown.
- Maintain leases for running sessions and backing images.
- Evict only owned, unleased entries with no dependent overlays.
- Preserve enough checkpoint data to explain an interrupted preparation.
- Treat sidecar clone/identity rules as profile code.

For macOS, preserve consistency between restored disks and associated identity/auxiliary state. Do not randomly regenerate personalization identity when cloning. Concurrent clones require their own profile acceptance test.

### 14.4 Gradle and download caches

Share verified immutable download blobs when useful. Keep guest Gradle execution state, daemons, lock files and native caches isolated by the relevant environment/platform.

Do not copy the developer's entire Gradle user home into images. Project Wrapper archives and repository artifacts can be prewarmed separately.

Offline mode means all required runtime packages, media, restore prerequisites, Wrapper distributions and project dependencies are available. Preparing OS images alone does not make every future application build offline.

### 14.5 Resume behavior

Test interruption at:

- Source download.
- Image conversion.
- Installer reboot.
- macOS first-boot/finalization boundary.
- Toolchain provisioning.
- Application compilation.
- Artifact collection.

Each stage must declare whether it can resume, retry from a checkpoint or must discard owned partial state. Never reuse an incomplete image because its file happens to exist.

## 15. Diagnostics and developer experience

### 15.1 Doctor report

Show:

- Host OS/architecture and supported accelerator availability.
- Selected targets and whether each is accelerated, emulated or unqualified.
- Runtime package availability and version compatibility.
- Image states and exact preparation steps still needed.
- Toolchain/Wrapper conflicts.
- Missing native variants and declared input paths.
- Estimated resource reservation from configured limits.

Do not boot guests during an ordinary configuration pass. Doctor is an explicit task for live inspection.

### 15.2 Progress stages

Follow the shared [build progress and logs](gradle-plugin-plan.md#build-progress-and-logs)
contract. The coordinator combines worker and guest events for each target
and job. Report the start, measured progress and outcome of each step.

| Phase | Steps to report |
| --- | --- |
| Prepare the VM | Check prerequisites, reuse or download and verify inputs, install or restore the OS, wait for user setup, provision and validate the toolchain. |
| Run the build | Allocate and boot the VM, connect the agent, transfer the workspace, run each producer and Gradle task, compile, link, test, assemble, inspect and smoke-test the bundle. |
| Collect results | Transfer outputs and reports, verify sizes and digests, publish the validated files, shut down or retain the VM and release leases. |

Redact secrets before sending events to the Gradle console, the per-job log
file and IntelliJ IDEA. Stream bounded detail and link each step to its log. Show
bytes or file counts when known and the current operation otherwise. Mark
reused steps and waits explicitly. On cancellation, disconnect or worker
exit, preserve the last step, backend diagnostics and safe resume point.

### 15.3 Failure records

Include:

- Error category and operation.
- Target and environment identity.
- Exit status or backend error.
- Relevant user declaration.
- Diagnostic log paths.
- Whether a retained instance/checkpoint exists.
- Suggested corrective action derived from the actual failure.

Example: distinguish a missing linux-arm64 codec variant from a Windows SDK installation failure or a library found only in the build VM.

### 15.4 Application outputs

Use:

- build/goldberry/<target>/app/
- build/goldberry/<target>/archives/
- build/goldberry/<target>/test-results/
- build/goldberry/<target>/reports/

Keep per-job transient diagnostics separately so failed attempts do not overwrite a successful distribution's provenance.

## 16. Verification strategy

Testing should prove product behavior and concrete failure modes. Do not replace guest execution with a large suite that only mirrors DTO getters or DSL setters.

### 16.1 Representative fixture application

Create one small Goldberry app with:

- KDL, CSS and representative packaged resources.
- A deterministic smoke-test mode.
- A custom FFM primary library.
- A second native library used by the first.
- A downcall returning a known value.
- An upcall invoking Java.
- A small runtime data file.
- A separate Gradle subproject that can produce the native libraries.

The fixture should run as a JVM app, in guest JVM tests, in native tests and as a packaged native executable.

### 16.2 Test levels

| Level | Purpose | Representative cases |
| --- | --- | --- |
| Model/algorithm tests | Validate state and identity logic | Variant selection, path normalization, cache keys, state transitions |
| Gradle TestKit | Validate actual Gradle integration | DSL, lazy tasks, configuration cache, composite build, guest task reference |
| Protocol tests | Validate process boundaries | Version mismatch, cancellation, backpressure, incomplete transfer |
| Native smoke tests | Validate FFM and engine integration | Shared load, boot, orderly stop, unexpected worker exit |
| Image recipe tests | Validate installer/provisioning behavior | Seed consumed, agent ready, compiler available, resumed preparation |
| Application integration | Validate requested product workflow | Wrapper build, custom native dependency, reports returned |
| Distribution acceptance | Validate end-user result | Moved bundle, changed working directory, clean runtime profile |

Use Gradle TestKit for the plugin fixtures. [TestKit][S27].

### 16.3 Required regression cases

1. No VM/download starts during project configuration.
2. A selected missing variant fails before VM startup.
3. Artifact selection follows the target, even when the host differs.
4. A build script selecting a dependency by OS sees the guest OS.
5. Guest mode never recursively starts another matrix.
6. The full multi-project/composite build stages correctly.
7. The project Wrapper version is used.
8. An incompatible explicit launcher is diagnosed.
9. fromGuestTask executes only inside the guest.
10. A wrong-architecture library is rejected before loading.
11. A missing supporting library is detected.
12. Conflicting library destination names fail clearly.
13. Linux library aliases survive staging and archiving.
14. Windows JVM and native launch modes both load supporting DLLs.
15. macOS dylib runpaths work after relocation.
16. The bundle runs from a path containing spaces and another working directory.
17. A source-only edit reuses the environment.
18. A provisioning change invalidates the environment.
19. A runtime library change invalidates the appropriate staging/package/tests.
20. Cancellation releases leases and does not publish a partial ready image.
21. A native worker crash does not crash the Gradle daemon.
22. A clean runtime lacks optional development packages and still runs the bundle.
23. Native tests and application resources are returned with target-specific reports.
24. Two independent workers can coexist without shared mutable VM sidecars.
25. Host development selects host libraries even when the guest matrix excludes the host.
26. A guest producer with ambiguous output roots fails with a targeted diagnostic.
27. A materialized native plan changes when producer output changes, without pretending the pre-dispatch plan already contained those bytes.
28. Apply [native distribution acceptance](verification.md#native-distribution-acceptance)
    to a fresh VM, a reused image and an interrupted collection. Compare step
    order and outcomes across the console, log file and IDEA for each target.

### 16.4 Platform acceptance

Qualify each advertised host/guest/backend combination with real execution. Emulated and accelerated results are separate records.

A target is build-qualified only after:

- Its environment can be prepared/reused.
- Its application can compile and run.
- Its custom native dependency fixture passes.
- Its native tests and reports work.
- Its clean-runtime distribution test passes.
- Cancellation and one recovery case pass.

Rendering qualification is additional. Record the exact graphics/display profile and tests instead of inferring broad graphics support from OS boot.

### 16.5 Performance measurements

Measure separate stages:

- Cold acquisition and environment preparation.
- Cached environment startup.
- Workspace transfer for an unchanged tree and a small edit.
- Native compilation.
- Native dependency producer execution.
- Tests and bundle validation.
- Artifact collection and shutdown.

Report hardware, memory, accelerator, guest profile, inputs and cache state. Do not promise a millisecond VM start or native-speed emulation.

Use measurements to prioritize transfer reuse, package resolution reuse, limited warm sessions and concurrency. Memory snapshots and persistent warm pools should follow correctness and compatibility evidence.

## 17. Implementation roadmap and work packages

The roadmap is dependency-based rather than a speculative calendar. Shared-engine integration and macOS bootstrap contain uncertainty that must be reduced before scheduling the full release.

### Phase 0 — Freeze contracts and retire integration risks

**Outcome:** tested feasibility boundaries and an agreed v1 model.

Work packages:

- P0-01: freeze product scope, target IDs and runtime-library semantics.
- P0-02: select initial host/guest Java, Gradle and Native Build Tools matrix.
- P0-03: pin upstream source revisions and identify the shared-QEMU patch set.
- P0-04: prove shared QEMU through FFM on Linux and Apple Silicon.
- P0-05: prove the combined engine still boots the Ambrosia macOS profile.
- P0-06: prove the aggregate target-selection mechanism in a small TestKit build.
- P0-07: identify the Windows TPM integration approach.
- P0-08: inspect macOS account/agent bootstrap options and define the guided milestone.
- P0-09: choose binary-inspection implementation and define supported metadata.

Acceptance:

- A real Java worker boots and stops a guest through the shared library.
- A fresh worker restart and two-worker run succeed.
- A packaged macOS worker has a demonstrated signing/entitlement path.
- The selected guest profile boots with the merged Reims changes.
- Remaining unsupported cells and bootstrap gaps are documented without marking them complete.

**Dependency:** macOS and Windows qualification must not be inferred from Linux success. Gradle/model work may proceed in parallel with platform spikes.

### Phase 1 — Core models, worker and local runtime distribution

**Outcome:** a controlled local VM service implemented as per-VM workers.

Work packages:

- P1-01: implement versioned target/profile/job/result records.
- P1-02: [host runtime package manifest, resolution and compatibility checks](verification.md#guest-engine-releases).
  Local Linux x64 installation passed. Hosted release qualification remains open.
- P1-03: implement the C ABI and Java FFM binding.
- P1-04: implement worker control, events, liveness and cancellation.
- P1-05: implement image-operation worker and disk ownership rules.
- P1-06: implement libarchive seed-media helpers.
- P1-07: implement instance leases, sidecar ownership and atomic publication primitives.

Acceptance:

- Runtime packages install without an end-user native toolchain or VM manager.
- A worker crash becomes a structured job failure.
- A stopped instance can be disposed without touching unrelated files.
- Disk operations reject active/conflicting ownership.
- Generated media have the expected label/files and are consumed by a real guest.

### Phase 2 — Gradle plugin and guest execution seam

**Outcome:** the accepted API produces a correct execution plan.

Work packages:

- P2-01: implement managed DSL properties and target registration.
- P2-02: apply/reuse application and Native Build Tools conventions.
- P2-03: register target and aggregate tasks lazily.
- P2-04: implement Build Service resource/session coordination.
- P2-05: implement workspace-root/snapshot model and materialization.
- P2-06: implement guest context and recursion prevention.
- P2-07: implement guest-agent process/log/artifact protocol.
- P2-08: implement target-specific output collection.

Acceptance:

- Configuration performs no downloads or VM operations.
- TestKit exercises representative Kotlin and Groovy builds.
- A multi-project fixture uses its own Wrapper and correct application subproject.
- A guest evaluates platform-sensitive project logic correctly.
- Cancellation, nonzero Gradle exit and artifact failure are separately reported.

Use a deterministic backend test double for fast orchestration tests, but retain real-VM acceptance before marking the feature complete.

### Phase 3 — Complete Linux x64 application workflow

**Outcome:** the first useful product slice.

Work packages:

- P3-01: [Linux x64 cloud-image acquisition and NoCloud provisioning](verification.md#linux-x64-cloud-image).
- P3-02: provision GraalVM, Native Image prerequisites and agent.
- P3-03: build the fixture application through its Wrapper.
- P3-04: support one local runtime-library directory with an entry and supporting library.
- P3-05: [generate the runtime descriptor and implement path(name)](verification.md#native-library-descriptors).
- P3-06: return a directory distribution and native test reports.
- P3-07: verify environment reuse and changed-source execution.

Acceptance:

- A Goldberry app compiles in the managed guest.
- Its custom FFM call and callback run.
- Supporting native files and application resources are present.
- The moved directory distribution runs.
- A Java/KDL/CSS edit does not reinstall the OS or toolchain.
- A toolchain identity change does invalidate the environment.

This milestone is more valuable than a generic VM manager with no application packaging integration.

### Phase 4 — Native dependency sources and packaging contract

**Outcome:** application-native dependencies work through all supported source types.

Work packages:

- P4-01: complete local-source normalization and collision handling.
- P4-02: implement classifier archive resolution and extraction rules.
- P4-03: implement guest task source wiring and declared-output collection.
- P4-04: define published native variant metadata and Goldberry module integration.
- P4-05: ELF inspection and dependency findings for [Linux x64](verification.md#linux-x64-guest-elf-inspection)
  and [Linux ARM64](verification.md#linux-arm64-guest-builds).
- P4-06: separate runtime descriptors from provenance reports.
- P4-07: implement ZIP packaging and tested link/mode behavior.

Acceptance:

- Files, a repository archive and a guest producer yield equivalent runtime layouts.
- The host producer marker is never created.
- Missing variants, wrong architecture, missing support libraries and collisions fail clearly.
- Runtime-file changes invalidate consumers without rebuilding the OS image.
- The archive extracts into a runnable moved distribution.

### Phase 5 — Linux ARM64 and Windows AMD64

**Outcome:** the same application API works across additional targets.

Work packages:

- P5-01: [Linux ARM64 recipe and native fixture](verification.md#linux-arm64-guest-builds).
- P5-02: qualify [accelerated and emulated execution separately](verification.md#linux-guest-accelerators).
  Keep accelerated ARM64 hosts open until tested on matching hardware.
- P5-03: implement Windows installer/answer-file flow.
- P5-04: integrate firmware, drivers and TPM state.
- P5-05: install and validate MSVC/Windows SDK/GraalVM.
- P5-06: implement PE inspection and side-by-side DLL packaging.
- P5-07: validate JVM and Native Image DLL loading independently.

Acceptance:

- The target image can be created and reused.
- The same logical codec dependency works for each target variant.
- Windows installation and first provisioning complete through the documented recipe.
- A dependent DLL works in both JVM tests and the packaged executable.
- Output/report paths do not collide between targets.
- Emulation is visible in diagnostics and obeys the configured policy.

### Phase 6 — macOS ARM64 image and application workflow

**Outcome:** a correctly labelled macOS preparation and build flow.

Work packages:

- P6-01: wrap reims-restore as a C ABI with progress/cancellation.
- P6-02: implement persistent restore checkpoints and finalization.
- P6-03: implement a resumable guided account/agent setup path.
- P6-04: provision Xcode command-line tools and GraalVM.
- P6-05: implement Mach-O inspection and relocatable directory layout.
- P6-06: validate actual Goldberry app/native fixture execution.
- P6-07: implement unattended bootstrap if it is feasible for the pinned profile.

Acceptance for the guided milestone:

- Java drives restore through FFM.
- Interrupted preparation resumes at a valid stage.
- Setup completion is distinguished from restore completion.
- The prepared image builds/tests/packages the application.
- A relocated dylib bundle runs.

Additional acceptance for unattended support:

- A fresh local preparation reaches agent readiness without manual account/setup interaction.
- The flow works from supported source media and after a relevant image recipe update.
- Failures explain whether acquisition, restore, first boot or provisioning failed.

Do not hide the guided/unattended distinction in release notes or doctor output.

### Phase 7 — Clean-runtime qualification and recovery

**Outcome:** supported targets produce usable distributions and recover correctly.

Work packages:

- P7-01: create reusable clean runtime validation profiles.
- P7-02: run the full native fixture matrix.
- P7-03: exercise interrupted download/install/restore/build/collection recovery.
- P7-04: verify configuration-cache and target-filter behavior.
- P7-05: validate lease-aware cleanup and retained instances.
- P7-06: validate parallel worker/session behavior.
- P7-07: qualify optional rendering test profiles separately.

Acceptance:

- A bundle passes without optional development packages.
- A cancelled job cannot mark an incomplete image READY.
- A worker failure leaves the Gradle daemon usable.
- Active overlays and sidecars cannot be evicted.
- Reports describe exact target/profile/backend versions.

### Phase 8 — Distribution, documentation and public beta

**Outcome:** installable, documented runtime/plugin packages with reproducible maintenance inputs.

Work packages:

- P8-01: publish plugin metadata and versioned native runtime manifests.
- P8-02: validate clean-host runtime installation on the primary hosts.
- P8-03: complete macOS runtime signing validation.
- P8-04: bundle notices and matching source/patch information for native components.
- P8-05: publish executable examples for no-extra-library, local-library, repository-library and guest-built-library apps.
- P8-06: document target baselines, emulation behavior and guided macOS preparation status.
- P8-07: record cold/warm performance measurements.
- P8-08: implement only the cache/concurrency improvements justified by those measurements.

Acceptance:

- A clean supported host can prepare an environment and build the example without installing a VM manager.
- The published compatibility matrix matches observed tests.
- The plugin uses the project's Wrapper and reports unsupported combinations clearly.
- Every documented example is covered by a real acceptance fixture.
- Remaining experimental cells and optional capabilities are labelled explicitly.

## 18. Dependency order and parallel work

~~~mermaid
flowchart TD
    A["Phase 0: contracts and native proof"] --> B["Phase 1: runtime foundation"]
    A --> C["Phase 2: Gradle and guest seam"]
    B --> D["Phase 3: Linux application workflow"]
    C --> D
    D --> E["Phase 4: native packaging"]
    E --> F["Phase 5: Linux ARM64 and Windows"]
    B --> G["Phase 6: macOS restore and bootstrap"]
    E --> G
    F --> H["Phase 7: clean runtime and recovery"]
    G --> H
    H --> I["Phase 8: packaged public beta"]
~~~

The macOS feasibility spike belongs early in Phase 0 even though the complete recipe appears later. Otherwise the most uncertain platform could remain undiscovered until the rest of the product is finished.

Suggested parallel workstreams:

| Workstream | Main ownership | First integration point |
| --- | --- | --- |
| Gradle/coordinator | DSL, tasks, workspace, guest protocol | Linux application job |
| Native VM/image runtime | Shared QEMU, FFM, disk/media utilities, recipes | Booted guest with agent |
| Native dependency/distribution | Sources, manifests, loaders, inspection, archives | Custom FFM fixture |

Do not assign a confident delivery date until the shared-engine, TPM and macOS bootstrap spikes have produced evidence. Estimate the remaining implementation from demonstrated prototypes and an agreed support matrix.

## 19. Definition of done and release claims

### 19.1 First useful internal milestone

Done when a Linux x64 Goldberry application:

- Builds inside the FFM-managed VM.
- Uses its own Wrapper.
- Uses one custom native runtime dependency with a supporting library.
- Runs a native test and a packaged smoke test.
- Returns a runnable distribution and reports.
- Reuses the environment after an application source edit.

### 19.2 Public beta

Done when all advertised targets satisfy their recorded acceptance criteria, with:

- Files, repository artifacts and guest-produced native sources.
- Stable runtime descriptor/loading behavior.
- Directory and ZIP outputs.
- Correct failure/cancellation/recovery semantics.
- Validated distributed host runtime packages.
- Clear profile and emulation requirements.
- Guided macOS first setup labelled as guided if still required.

### 19.3 Fully unattended image creation

This is an additional product claim. It requires fresh preparation of every advertised target without manual OS/account setup, including the macOS bootstrap milestone.

Do not equate a four-target application build using already prepared images with a four-target fully unattended image-creation feature.

### 19.4 What this plan does not claim

Qualifying the current host and hosted Gradle tasks leaves the guest engine, image recipes, runtime performance and guest-built application checks open. Record evidence for each proposed host and guest combination separately.

## 20. Risk register and concrete mitigations

| Risk | Product consequence | Mitigation and gate |
| --- | --- | --- |
| UTM/Reims patch incompatibility | Shared macOS-capable backend unavailable | Early combined-engine build and real Ambrosia boot |
| QEMU process-global lifecycle | Gradle crash or unreliable restart | One controlled worker per VM; fresh process on restart |
| macOS entitlement/signing mismatch | HVF fails in shipped package | Validate the signed main executable on a clean host |
| Windows TPM/control mismatch | Windows profile cannot meet its chosen requirements | Separate embedded TPM integration proof |
| macOS restore mistaken for provisioning | Image never reaches a usable build account | Explicit account/agent milestone and state |
| Cross-architecture build cost | Slow Native Image execution | Visible emulation policy and measured target timings |
| Host task executes native producer | Wrong-architecture library | Guest task path model; host-marker acceptance test |
| Host dependency resolution leaks into target | Wrong platform artifact | Guest project evaluation and target-specific configurations |
| Supporting library absent | App works only on build machine | Dependency graph, relocated fixture and clean-runtime test |
| Compiler VM masks runtime requirement | False packaging success | Independent runtime baseline qualification |
| Incomplete cache identity | Stale or incompatible reuse | Separate environment/workspace/native/package identities |
| Shared mutable VM sidecars | Corruption or identity conflicts | Explicit clone rules, leases and concurrent-instance tests |
| Source tree or composite build incomplete | Guest build differs from user's build | Root manifest and multi-project/composite fixtures |
| Mutable versions or unsupported tools | Non-repeatable preparation | Exact inputs, lock records and compatibility matrix |
| Native component distribution obligations omitted | Runtime package cannot be shipped as intended | Notices, source/patch records and release review before publication |

The final row is a packaging work item, not a legal conclusion about a particular linking arrangement. User-side OS creation also does not replace the selected OS's installation prerequisites.

## 21. Decisions to record as ADRs

1. **ADR-001:** application build orchestration and local execution scope.
2. **ADR-002:** shared QEMU through FFM in one worker per VM.
3. **ADR-003:** reuse Native Build Tools and the project Wrapper.
4. **ADR-004:** separate environment, workspace and distribution identities.
5. **ADR-005:** runtime native-library contract and target variant metadata.
6. **ADR-006:** guest-only producer task references.
7. **ADR-007:** runtime descriptor versus provenance report.
8. **ADR-008:** platform loader policy for JVM and Native Image modes.
9. **ADR-009:** Route B OS image creation and macOS guided/unattended stages.
10. **ADR-010:** initial cache guarantees, cancellation and ownership.
11. **ADR-011:** compatibility/support matrix and release qualification.

Each ADR should capture the chosen behavior, rejected alternatives relevant to the decision, consequences and evidence needed to revisit it. Avoid turning every class or property name into an architectural decision.

## 22. Initial implementation backlog

The first sequence of reviewable changes should be:

1. Add model/schema skeletons, compatibility policy and initial ADRs.
2. Add the shared-engine feasibility harness and native patch manifest.
3. Add worker protocol, capability discovery and a real FFM boot smoke test.
4. Add managed DSL and target tasks with a deterministic backend fixture.
5. Add guest agent, Wrapper execution and workspace materialization.
6. Add Linux image recipe and environment readiness validation.
7. Build the first user application end to end.
8. Add local runtime-library staging, descriptor and path helper.
9. Add the primary/supporting-library FFM fixture.
10. Add repository artifacts and fromGuestTask.
11. Add target inspectors/layouts and clean-runtime validation.
    [Linux x64 counter verified](verification.md#linux-x64-guest-elf-inspection).
    Other platforms and reusable clean profiles remain open.
12. Extend and qualify the remaining OS recipes.
    [Linux ARM64 on Linux x64](verification.md#linux-arm64-guest-builds)
    passed the custom Native Image build and clean relocation checks
    under TCG. Windows and macOS remain open.

Each change should include the minimum meaningful fixture needed to establish its contract. Keep a runnable application path throughout implementation.

## 23. Source register

These primary sources establish the external component behavior used by the plan. They do not establish that the proposed Goldberry implementation already exists. Source branches and documentation can change; pin exact revisions when implementation begins.

| ID | Source | Supports |
| --- | --- | --- |
| S01 | Gradle compatibility matrix | Java/Gradle compatibility baseline |
| S02 | UTM architecture | Shared engine and process lifecycle reference |
| S03 | UTM QEMU build options | Shared-library build option |
| S04 | UTM QEMU build definitions | Shared engine and image-tool builds |
| S05 | Reims QEMU build definitions | Inspected fork integration point |
| S06 | reims-restore pipeline | Reusable restore API |
| S07 | reims-restore design | Restore and first-boot behavior |
| S08 | GraalVM Native Image | Platform build prerequisites |
| S09 | QEMU system introduction | Accelerators and emulation |
| S10 | Reims project | macOS machine/boot approach |
| S11 | Native Build Tools Gradle plugin | Existing Gradle integration |
| S12 | Gradle Wrapper | Project Gradle distribution selection |
| S13 | Apple hypervisor entitlement | HVF process entitlement |
| S14 | Apple distribution signing | Entitlements on main executable |
| S15 | qemu-img manual | Disk operations and backing images |
| S16 | libarchive ISO9660 | Configuration-media support |
| S17 | cloud-init NoCloud | Linux seed configuration |
| S18 | Windows DVD/answer-file setup | Separate answer-file media |
| S19 | QEMU TPM | Emulator-backend integration |
| S20 | libtpms | Software TPM library |
| S21 | GraalVM FFM support | Native Image foreign-call configuration |
| S22 | Gradle variants/attributes | Native artifact selection foundation |
| S23 | JDK SymbolLookup | Path-based native lookup |
| S24 | Linux loader manual | ELF runtime dependency lookup |
| S25 | Windows DLL loader | Primary/supporting DLL search behavior |
| S26 | Apple runpath libraries | Mach-O relocation approach |
| S27 | Gradle TestKit | Plugin integration fixtures |

[S01]: https://docs.gradle.org/current/userguide/compatibility.html
[S02]: https://github.com/utmapp/UTM/blob/main/Documentation/Architecture.md
[S03]: https://github.com/utmapp/qemu/blob/8ab298bc52158e52bbaf91b7f91b75d46d7384c9/meson_options.txt
[S04]: https://github.com/utmapp/qemu/blob/8ab298bc52158e52bbaf91b7f91b75d46d7384c9/meson.build
[S05]: https://github.com/steelbrain/qemu-reims-vgpu/blob/6770eb3195623444f7624ec2c86f2d998f54af14/meson.build
[S06]: https://github.com/steelbrain/reims-vgpu/blob/2b6b3c5592bb881970a97609ef6a91151cf0fc44/crates/reims-restore/src/pipeline.rs
[S07]: https://github.com/steelbrain/reims-vgpu/blob/2b6b3c5592bb881970a97609ef6a91151cf0fc44/crates/reims-restore/docs/design.md
[S08]: https://www.graalvm.org/latest/reference-manual/native-image/
[S09]: https://www.qemu.org/docs/master/system/introduction.html
[S10]: https://github.com/steelbrain/reims-vgpu
[S11]: https://graalvm.github.io/native-build-tools/latest/gradle-plugin.html
[S12]: https://docs.gradle.org/current/userguide/gradle_wrapper.html
[S13]: https://developer.apple.com/documentation/bundleresources/entitlements/com.apple.security.hypervisor
[S14]: https://developer.apple.com/documentation/xcode/creating-distribution-signed-code-for-the-mac
[S15]: https://www.qemu.org/docs/master/tools/qemu-img.html
[S16]: https://github.com/libarchive/libarchive/wiki/FormatISO9660
[S17]: https://docs.cloud-init.io/en/latest/reference/datasources/nocloud.html
[S18]: https://learn.microsoft.com/en-us/windows-hardware/manufacture/desktop/boot-from-a-dvd?view=windows-10
[S19]: https://www.qemu.org/docs/master/specs/tpm.html
[S20]: https://github.com/stefanberger/libtpms
[S21]: https://www.graalvm.org/jdk25/reference-manual/native-image/native-code-interoperability/ffm-api/
[S22]: https://docs.gradle.org/current/userguide/variant_attributes.html
[S23]: https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/foreign/SymbolLookup.html
[S24]: https://man7.org/linux/man-pages/man8/ld.so.8.html
[S25]: https://learn.microsoft.com/en-us/windows/win32/dlls/dynamic-link-library-search-order
[S26]: https://developer.apple.com/library/archive/documentation/DeveloperTools/Conceptual/DynamicLibraries/100-Articles/RunpathDependentLibraries.html
[S27]: https://docs.gradle.org/current/userguide/test_kit.html

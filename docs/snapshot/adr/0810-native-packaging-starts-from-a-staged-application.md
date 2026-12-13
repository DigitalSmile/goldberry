# ADR-0810: Native packaging starts from a staged application

- **Status:** Proposed
- **Date:** 2026-12-13
- **Relates to:** [ADR-0159](../../../book/src/adr/0159-a-native-image-carries-its-own-library.md) ·
  [ADR-0785](0785-one-gradle-application-plugin-owns-desktop-launches.md)

## Context

Embedding shared libraries gives users a single executable but requires a
writable location from which to load code. Some applications need to run
without extraction. Others distribute libraries or themes as separate files.
An installer must preserve the exact layout tested on the target, including
any files covered by a signature.

## Decision

Have the application plugin stage one runnable directory per target. Resolve
versioned static or dynamic inputs from GitHub Releases for those modes.
Keep embedded libraries available for compatibility. For static builds,
generate a private table of native addresses from each module's export list.
The Java bindings can use the same foreign function descriptors without
depending on the executable's dynamic exports.

Compile the table into the merged archive alongside the code it names.
Give each selected module a small `@CFunction` bridge compiled by the
image builder's JDK. This keeps GraalVM off the toolkit's JVM dependency
graph. Capture the bridges and layout text at image build time. Resolve
each address in the running process so relocation remains safe. Continue
to check ABI versions and layouts before using the bindings.
The native bindings module owns the lookup and its temporary memory.
Export it only to the three optional native loaders so the common module
and toolkit stay independent of foreign memory.

Keep the archive probe, release manifest and application linker aligned
with the oldest supported system libraries. A merged archive retains
references to platform functions. On the Linux glibc 2.28 baseline, for
example, AsmJit's shared memory calls require an explicit link to `librt`.

Keep WebView separate from the static host link. Linking its Linux shim
would require GTK and WebKit at process startup, even for applications
that never open a page. An explicit shared shim can still be supplied at
launch. Do not search beside a static executable for unrequested code.

Choose application resource placement separately. Derive launch, smoke tests,
portable archives and installers from the staged layout. Finish layout changes
before signing. Verify the final deliverable. Give the CLI and IDE the same
per-step events and verified artifact paths.

Split the woven application JAR only for external and hybrid placement.
Stage selected files with their JAR paths. Give the compiler a deterministic
JAR of the remaining entries and a list of external names owned by the
application module. Keep the complete JAR for tracing. Changing an external
file's contents should leave both compiler inputs unchanged. A new path
requires an image rebuild so adding files beside an installed application
cannot override embedded resources.

Resolve external files relative to the executable at runtime. Preserve
the original module or loader when resolving imports and opening assets.
Check real paths before opening files. An indexed file that goes missing
is a packaging error and must identify its origin.

Place the checksum manifest inside the plugin JAR signed for Maven Central.
Check that copy against the production ZIPs before publication. Local
rehearsals can supply a separate trusted file. For numbered
versions, derive the GitHub tag and asset name from the plugin version,
target and linkage. Explicit local inputs take precedence and snapshots
require them. Cache downloads by digest and filename in the Gradle user
home so a clean build can still run offline. Publish a cache entry only
after checking the digest and recheck it whenever reading the ZIP.

Verify the exact bytes used for extraction and accept
only the file layout for the requested release, target and linkage. Publish
the selected inputs as one directory after validation. Keep diagnostic logs
outside that directory so a cached result never replays another attempt's
diagnostics. Dynamic builds resolve the host independently of distribution
targets. Fix the loading mode when building the image and locate the
executable at runtime so moving the directory preserves the installation.
Package static inputs only for toolchains that link the complete archive
and run the ABI probe. MinGW-built dependencies still need an MSVC path.

## Alternatives considered

Putting static archives in the existing classifier jars would increase every
JVM download. Exporting the entire native surface from the executable relies
on platform linker behavior. Separate IDE packaging logic would duplicate the
plugin's target selection, signing and validation rules.
An unauthenticated checksum fetched alongside a ZIP could be replaced
together with that ZIP. Depending solely on Gradle's task output cache
would require an identical selection of optional modules for offline reuse.

## Consequences

The release pipeline must produce compatible link inputs for each target.
Hosted builders must transport directories and installers as well as single
executables. External application assets need a resolver that preserves their
origin. The existing embedded behavior remains in place during qualification.
[Plan](../../gradle-plugin-plan.md#native-distributions) ·
[Acceptance](../../verification.md#native-distribution-acceptance)

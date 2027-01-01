# ADR-0861: Application migrations preserve JDK behavior

## Status

Accepted on 2026-12-27.

## Context

Changes to JDK APIs can affect text encoding, the order of seeded
playlists and how long a file stays available. These choices are
visible to applications even when the code still compiles.

## Decision

Make the existing behavior explicit at each call site and test it.

Read the version resource with an ISO-8859-1 reader. This preserves the
byte mapping used by `Properties.load(InputStream)`. Let `Properties`
continue to interpret escapes. Close the reader on every exit.

For the Showcase player, select the `Random` algorithm by name through
`RandomGeneratorFactory`. Pass a fresh generator seeded with the signed
playlist hash to `Collections.shuffle(List, RandomGenerator)`. Selecting
the default algorithm could change the next track. A shared generator
would let one request change the order seen by another. Keep this choice
local to [playlist order](../../../book/src/adr/0623-the-showcase-rebuilds-a-familiar-product-from-the-stock-widgets.md).

Read the Showcase's self-contained `logback.xml` with the owning
module's resource stream. Close it after configuration. Keep the
fallback to Logback's default search if the file is missing or the
parser fails. The embedded configuration needs no base URL for relative
includes or file watching.

For [foreign metadata](../../../book/src/adr/0339-a-foreign-call-is-registered-because-it-exists-not-because-a-run-reached-it.md),
index compiled classes in packages ending in `.calls`. Nested classes
can own descriptors, so the list must include them. Package the sorted
UTF-8 names with the module. Use this index on the class path and module
path without opening a code source. Tests compare the entire list with
compiled output, independently of the Gradle file pattern.

The Showcase microphone already keeps a bounded recording in memory.
Give each player a private [media provider](../../../book/src/components/media.md#tracks-subtitles-and-the-network)
that opens a fresh seekable WAV for each play. A reader closing on a
worker can finish without racing deletion or changing the next reader's
position. Playback uses memory for the WAV bytes while that reader is
live. Discarding a recording drops the player and the original samples.

## Process-owned paths

Native libraries can outlive the last window. A shared arena can hold
a library for the life of the JVM and a later confined lookup can
reopen the same file. Keep successful extractions until orderly process
exit. Accept only simple file names inside a private directory, create
each file exclusively and roll back just the paths created by the failed
attempt. A supplied installation or override stays outside this mechanism.

For Media and Vector, the classifier contains a library and its layout
or build properties. Let the owning module open each resource once.
An absent properties file means the classifier is unavailable. If it is
present, require the matching library and extract both files together.
Close both input streams even on an incomplete or failed extraction.

Use one shutdown hook per loaded copy of the common module. Register
only generated paths on the default file system, parents first. Keep
the original registration order and delete in reverse without following
links or recursively deleting a directory. The hook retains the common
module until shutdown. It takes no application callbacks and inherits
neither a context class loader nor thread-local values from the caller.

Recheck the creation time and any file key before deleting. For every
regular file also compare its SHA-256 digest. A file system can
reuse the key and timestamps together.
Digest libraries while copying them and drag files from the bytes being
offered. Only shutdown needs a separate read. This cannot distinguish
a byte-identical replacement with the same metadata or prevent a
concurrent change between checking and deleting.

Cleanup remains best effort. The hardware checks
found that Windows can keep a globally mapped DLL and its directory
locked until after the JVM exits. Avoid scanning another process's
temporary directories to recover these files.

For outgoing drags,
drop completion does not establish when the recipient has finished
reading. Retain generated files through process exit. Use a fresh
private directory and exclusive file creation for each Showcase offer.
This uses more temporary space across repeated drags and lets an
earlier recipient finish without a later write truncating its file.
On failure, roll back only paths created by that offer.

## Consequences

The application controls cover both class-path and module-path launches.
The [drag file lifetime](../../drag-out.md#file-lifetime) trades temporary
disk usage for the ability to finish reading after a drop.

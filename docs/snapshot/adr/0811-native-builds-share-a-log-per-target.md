# ADR-0811: Native builds share a log per target

- **Status:** Proposed
- **Date:** 2026-12-14
- **Relates to:** [ADR-0810](0810-native-packaging-starts-from-a-staged-application.md)

## Context

A native build spans Gradle tasks, compiler processes and sometimes
several hosted builders. A task action can report progress as it works.
Gradle bypasses that action on a cache hit, a skip or an up-to-date result.
A new ID for each action also makes a previous build hard to reconstruct.

## Decision

Use a Gradle build service for each application project. Generate the ID
when the service runs so configuration cache reuse starts a fresh report.
Give every target one ordered event stream and one text log under that ID.
Serialize writes per target. Identify a step by its task and step ID within
that stream. Use parent IDs for signing, notarization and hosted operations.

Combine action progress with Gradle's task completion events. Let an action
report its own result when it has more information, including separate
outcomes for multiple hosted targets. Fill missing outcomes from Gradle.
When Gradle reports completion, the listener owns the open step or creates
one for work that bypassed the action. Close it in the same scope so a
failure while recording the outcome still ends the step.
Keep the service and diagnostic files outside task inputs and outputs.

Read compiler streams one bounded line at a time. Filter credentials and
terminal controls before recording diagnostic text. Promote recognized
compiler phases to structured events. Replay the events in sequence
without running the tools again.

Render the terminal view from the same events after writing them to
the target log. Resolve Gradle's logging settings when a stream opens.
A cached task graph can serve clients with different console settings.
Only explicit rich, verbose and colored modes opt into decorations.
Let Gradle control the cursor and log levels. Throttle repeated counts
by the step's recorded elapsed time so replay uses the same samples.
Keep tool exits in the stream even when a compact view hides zero exits.

Sample network transfers on the Gradle task thread. A final sample
records received bytes. A separate check establishes integrity.
Record installer processes by tool name and exit code. Collection
checks the worker's smoke evidence. A local copy skips that step.
Report cancellation after cleanup so a mounted image can be detached
before the operation ends. Use the top-level outcome of collection for
the output list. A cancelled workflow can still have a completed target.

## Alternatives considered

Task actions alone miss restored work. A console parser depends on
Gradle's formatting and verbosity. A shared file for every target would
force clients to separate concurrent builders and coordinate unrelated
writes. Caching a log with a task's outputs would replay old diagnostics
as part of a new invocation.

Drawing over earlier console lines would interfere with Gradle's own
progress display when tasks run in parallel. A clock tied to the viewer
would hide nearly every intermediate update during a fast replay.

## Consequences

A consumer can follow one target or reconstruct a previous run using
the same records. Sequence numbers order each target independently.
Gradle can deliver completion callbacks after the next task starts, so
clients use the reported elapsed time for a step. Compiler lines that
look sensitive or exceed the buffer limit lose detail. Applications
must keep secrets out of build arguments and generated diagnostics.

The output summary reports measurements made in that invocation.
Omit the summary for a failed or cancelled target. Replaying a path
does not establish that the file is still present or unchanged.

[Plan](../../gradle-plugin-plan.md#build-progress-and-logs) ·
[Verification](../../verification.md#native-distribution-acceptance) ·
[Console checks](../../verification.md#native-build-console-and-tool-events)

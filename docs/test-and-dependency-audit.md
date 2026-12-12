What this repo does: Goldberry turns Java widgets or KDL markup and CSS into desktop windows. It lays out, paints and routes input through the same toolkit in a live application and in headless tests. I assumed one person using several windows, background image and media work, and parallel build jobs on shared or busy runners.

# Goldberry audit of tests, package ownership and class dependencies

**12 December 2026 · [Revision `73c9bf84`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31) · 25 findings at review · [Fixes and verification](verification.md#audit-fixes)**

The largest safe cut is one obsolete test class. **Retire four tests, merge seven narrower checks into existing tests, and keep the platform matrix.** Reducing test count alone would miss the largest sources of wasted work. Nine widget suites schedule 31.3 seconds of delays. Three architecture suites separately read the same bytecode. Several tests pass even when their subject fails.

| Question | Result |
|---|---|
| How much ran? | **15,976 passed, 158 skipped, 4 failed** across 19 ordinary Java suites, combining each suite’s latest result. All four failures share one missing workflow. [Checks and limits](#checks-and-limits) |
| Which tests should change? | [Failures and hangs](#must-fix) · [Weak checks and repeated work](#should-fix) · [Exact deletion and merge list](#test-dispositions) |
| Are the names and packages right? | All 4,612 Java files parsed. Paths and top-level names agree. [Test placement](#test-placement) covers 57 same-name cases. |
| Which packages should split? | [All 22 production and 24 test packages over ten types](#packages-over-ten-types) have a decision. Two production helpers fit existing packages. The larger changes belong in the tests. |
| Where are the cycles? | No cycles across the 19 Java projects. Inside them, 264 of 527 production packages and 596 of 2,455 top-level types belong to circular groups. [Dependency map](#dependency-map) |

**Reading the evidence.** *Reproduced* means a run or a small probe showed the outcome. *Mutation* means deliberately breaking one thing in an isolated copy to see whether a check caught it. *Trace* follows the source and callers. The findings and counts below describe the audited revision. Source links point to that revision so deleted tests and previous packages remain inspectable. The [previous audit](ponytail-audit.md) covers a different revision.

## Must fix

### 1. Retire the four CI tests whose workflow was removed

*Reproduced · Delete* · [`SharedJavaWorkflowTest.java` L18–87](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/tooling/build-logic/src/test/java/dev/goldberry/build/ci/SharedJavaWorkflowTest.java#L18-L87) · [`build.gradle` L62–70](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/tooling/build-logic/build.gradle#L62-L70) · [Removal commit](https://github.com/DigitalSmile/goldberry/commit/73c9bf849045643bf1dcf424b3f58ae2ffe6de31)

- **What this is** Four tests check the experimental four-runner workflow, its ordering and the shell script that ran native builds in parallel.
- **Problem** The audited commit deleted the workflow and both scripts. The static initializer at line 19 fails first, then the other three tests cannot initialize the class.
- **Fix** Delete the 87-line class and the `trial-natives.sh` input. Retire the trial instructions in [status](status.md#current-development), [TODO](TODO.md#downstream-gaps) and [verification](verification.md#shared-java-ci-trial), preserving past results.
- **If we skip it** A clean checkout fails `:build-logic:test` before it can say anything useful about the current CI configuration.

### 2. A class loader can receive another loader’s image

*Reproduced · Fix cache identity* · [`ImageSource.java` L113–125](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/main/java/dev/goldberry/widgets/core/image/ImageSource.java#L113-L125) · [`ImageSource.java` L171–179](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/main/java/dev/goldberry/widgets/core/image/ImageSource.java#L171-L179) · [`SharedStyleImages.java` L26–33](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/main/java/dev/goldberry/widgets/core/image/style/SharedStyleImages.java#L26-L33) · [`DirectStyleImages.java` L26–48](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/main/java/dev/goldberry/css/image/DirectStyleImages.java#L26-L48) · [`Registry.java` L103–139](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/main/java/dev/goldberry/css/image/Registry.java#L103-L139)

- **What this is** A widget or stylesheet can load `classpath:logo.gif` from the application that owns it. Both caches use the address string, and CSS also tracks pending and failed loads by that string.
- **Problem** Two independent loaders supplied the repository’s `hole.gif` and `pattern.gif` under that name. Direct loads returned widths 4 and 32. The shared widget loader and **both** CSS providers each returned 4 and 4.
- **Fix** Key classpath entries by the actual loader or anchor class and name. Carry that identity into cropped regions and CSS load tracking, and test both loader orders and a miss in one loader.
- **If we skip it** Two applications or plugins in one JVM can show each other’s resources. A failed lookup in one can suppress the other.

### 3. Canceling one image request cancels later requests for everyone

*Reproduced · Rewrite the identity assertions* · [`ImageLoader.java` L23–33](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/main/java/dev/goldberry/widgets/core/image/ImageLoader.java#L23-L33) · [`ImageCache.java` L68–115](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/main/java/dev/goldberry/widgets/core/image/ImageCache.java#L68-L115) · [`ImageCacheTest.java` L54–64](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/core/image/ImageCacheTest.java#L54-L64) · [`ImageCacheTest.java` L150–165](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/core/image/ImageCacheTest.java#L150-L165)

- **What this is** The shared loader publishes its own mutable `CompletableFuture`. Two tests require callers to receive the same future object.
- **Problem** Hold a supplier on a latch, start a second load of the same key, cancel it, then release the supplier. The first and third loads were both canceled. The supplier ran once, and the successful decode left the canceled entry in the cache.
- **Fix** Keep the cache’s future private and return a dependent copy to each caller. Check one decode, shared pixels and independent cancellation for whole images and regions. Retain the failed-load retry test.
- **If we skip it** One view can spoil the image for all other views. Eviction skips the exceptional entry even after the cache counts the decoded bytes.

### 4. An image source’s bytes can change after it becomes a key

*Reproduced · Fix ownership* · [`ImageSource.java` L72–76](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/main/java/dev/goldberry/widgets/core/image/ImageSource.java#L72-L76) · [`ImageSource.java` L220–251](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/main/java/dev/goldberry/widgets/core/image/ImageSource.java#L220-L251) · [`ShaderCode.java` L60–89](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/gpu/src/main/java/dev/goldberry/gpu/ShaderCode.java#L60-L89)

- **What this is** `ImageSource.Bytes` computes its key, equality and hash from a byte array. The factory copies its input, but the public record constructor and generated accessor share the array.
- **Problem** Mutating the constructor input changed the key. Mutating `data()` on a factory-created source changed its key too, and a map could no longer find that same object.
- **Fix** Move the input copy into the record constructor and return a copy from `data()`, as `ShaderCode.Bytecode` does. Test key, hash and decoding after both mutations.
- **If we skip it** A widget’s source can change under it, and the bytes decoded asynchronously can differ from the bytes used to look up the cache.

### 5. Three WebView timeouts can block forever

*Reproduced with a sleeping child · Fix all three* · [`WebviewExitTest.java` L49–56](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/native/libgoldberry/src/test/java/dev/goldberry/natives/webview/WebviewExitTest.java#L49-L56) · [`WebviewInitTest.java` L46–55](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/native/libgoldberry/src/test/java/dev/goldberry/natives/webview/WebviewInitTest.java#L46-L55) · [`WebviewSignInTest.java` L79–89](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/native/libgoldberry/src/test/java/dev/goldberry/natives/webview/WebviewSignInTest.java#L79-L89) · [`LitehtmlNativeJarTest.java` L129–147](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/html/src/test/java/dev/goldberry/html/litehtml/LitehtmlNativeJarTest.java#L129-L147)

- **What this is** Three tests launch a child JVM and wait 60 or 90 seconds for it to exit.
- **Problem** All read the output pipe to the end before killing a timed-out process. A JDK 25 child kept its pipe open after `waitFor` returned false. The read stayed blocked until the probe killed the child.
- **Fix** Redirect merged output to a temporary file as in `LitehtmlNativeJarTest`. On timeout terminate the child, bound the wait for termination, then read the file. Clean up on interruption too.
- **If we skip it** A frozen web engine or full output pipe can strand the runner until an outer job limit intervenes.

### 6. Nine decoder tests can spin on an early end of stream

*Trace · Merge the loops, keep every provider* · [`GStreamerAudioDecodeTest.java` L131–155](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/platform/linux/decoder/GStreamerAudioDecodeTest.java#L131-L155) · [`GStreamerVideoDecodeTest.java` L120–157](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/platform/linux/decoder/GStreamerVideoDecodeTest.java#L120-L157) · [`Fixtures.java` L166–184](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/platform/fixtures/Fixtures.java#L166-L184)

- **What this is** Each `flushAndSeek` test feeds five audio or seven video packets before seeking. The [decoder matrix](#decoder-matrix) lists all nine implementations.
- **Problem** Only `NeedsInput` advances the counter. A decoder returning `Ended` on each call leaves the loop running forever. The shared drain loop can also resend the end marker forever if the decoder keeps requesting input.
- **Fix** Put the warm-up in `Fixtures`. Fail on early end, missing input or a request for input after the end marker. Bound progress with a fixture-specific output limit and an outer hang guard.
- **If we skip it** A broken decoder can consume a CPU and hide the packet and provider that first went wrong.

### 7. A queue test sometimes releases a waiter before it exists

*Reproduced · Synchronize on entry* · [`FrameQueueTest.java` L59–112](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/engine/FrameQueueTest.java#L59-L112) · [`FrameQueue.java` L357–385](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/main/java/dev/goldberry/media/engine/FrameQueue.java#L357-L385) · [`FrameQueue.java` L582–590](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/main/java/dev/goldberry/media/engine/FrameQueue.java#L582-L590)

- **What this is** `waitingObtain` sleeps 50 ms and checks that a virtual thread’s result is unfinished. Three tests use this to infer that the worker is waiting for space.
- **Problem** An unstarted worker also passes that check. With one scheduler thread busy for 275 ms, the unmodified `releaseWaiters` test missed the release and timed out at line 81. The idle control passed.
- **Fix** Have the clock supplier count down a latch and return zero. Wait for that signal with a deadline before releasing, flushing or aborting. The supplier runs under the queue lock after the worker has recorded the release counter.
- **If we skip it** Busy runners can fail a working queue, and the flush and abort tests can pass without exercising a waiting worker.

### 8. The uploaded coverage report misses an entire binding mode

*Reproduced · Correct the aggregate* · [`linux.yml` L63–93](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/.github/workflows/linux.yml#L63-L93) · [`build.gradle` L96–147](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/build.gradle#L96-L147) · [`goldberry.java-conventions.gradle` L357–382](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/tooling/build-logic/src/main/groovy/goldberry.java-conventions.gradle#L357-L382) · [`build.gradle` L1–18](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/native/weaver/build.gradle#L1-L18)

- **What this is** CI tests ordinary classes and classes rewritten for native images. It promises to combine the two modes in one JaCoCo coverage report.
- **Problem** Gradle resolved 15 reflective inputs and **zero woven inputs** for the upload command. With `-Pgoldberry.nativeImage=true` the selection reversed. The report also included 1,236 `dev.goldberry.natives` class entries and no execution file from Weaver, contrary to the root build’s stated selection.
- **Fix** Select the intended projects and both runs’ outputs explicitly at the root. Merge coverage by source line for rewritten classes whose bytecode differs. Verify a line reached only in each mode and the exact module list before relying on the result.
- **If we skip it** The team may add duplicate tests for paths already covered or miss an entire untested path. A local per-project report and the uploaded aggregate answer different questions.

## Should fix

### 9. Linux binding checks lose sight of a sibling package

*Mutation · Fix the scan root* · [`LinuxBindingsTest.java` L39–50](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/platform/linux/LinuxBindingsTest.java#L39-L50) · [`BindingSurface.java` L49–73](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/platform/fixtures/BindingSurface.java#L49-L73) · [`LinuxBindings.java` L1–26](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/main/java/dev/goldberry/media/platform/linux/ffm/LinuxBindings.java#L1-L26) · [`PlatformDescriptors.java` L27–46](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/main/java/dev/goldberry/media/nativeimage/PlatformDescriptors.java#L27-L46)

- **What this is** The test checks that native-image metadata includes every foreign call and callback declared under the binding package.
- **Problem** Linux scans from `platform.linux.ffm.LinuxBindings`, while the other systems scan from their platform roots. I added a static callback descriptor to a temporary `platform.linux` class. All three Linux tests passed. Scanning from `LinuxDecoders.class` found it.
- **Fix** Use `LinuxDecoders.class` as the scan anchor for both checks and retain `LinuxBindings` as the expected list. Include a sibling-package example in the scan test.
- **If we skip it** A binding added beside the decoder or in the parent package can be absent from the generated metadata while the JVM tests pass.

### 10. Three replay tests accept two empty videos

*Trace · Strengthen* · [`FfmpegCliVideoDecodeTest.java` L152–169](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/ffmpegcli/FfmpegCliVideoDecodeTest.java#L152-L169) · [`GStreamerVideoDecodeTest.java` L159–175](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/platform/linux/decoder/GStreamerVideoDecodeTest.java#L159-L175) · [`VulkanVideoDecodeTest.java` L262–279](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/platform/vulkan/VulkanVideoDecodeTest.java#L262-L279)

- **What this is** `flushAfterTheEnd` decodes a clip, flushes, seeks to zero and compares frame hashes across both runs.
- **Problem** Immediate `Ended` on both passes produces two equal empty lists. FFmpeg’s extra check that the decoder stays ended passes too.
- **Fix** Compare the first pass to the expected frame count for the fixture, then compare the sequences. At minimum require a nonempty first pass. Test the helper with a decoder that immediately ends.
- **If we skip it** The replay check can report success even though the user would see no picture.

### 11. The GPU test can reuse the previous exception

*Mutation · Separate results* · [`GpuApiTest.java` L1231–1256](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/gpu/src/test/java/dev/goldberry/gpu/GpuApiTest.java#L1231-L1256)

- **What this is** `Misuse.otherThreads` checks that both closing a texture and beginning a frame from the wrong thread fail.
- **Problem** Both workers write into the same `AtomicReference`. Replacing `device.beginFrame()` with `return` in a temporary test copy still produced a pass on the software GPU. The first exception remained.
- **Fix** Clear the reference before starting the second worker, or check each operation in its own task. Bound the joins. Repeat the mutation and require the second assertion to fail.
- **If we skip it** A regression allowing frames on the wrong thread can go undetected.

### 12. The abort test wakes the consumer with a packet

*Mutation · Rewrite* · [`PacketQueueTest.java` L219–236](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/engine/PacketQueueTest.java#L219-L236) · [`PacketQueue.java` L203–215](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/main/java/dev/goldberry/media/engine/PacketQueue.java#L203-L215) · [`PacketQueue.java` L337–344](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/main/java/dev/goldberry/media/engine/PacketQueue.java#L337-L344)

- **What this is** `abort` promises to prove that a blocked consumer wakes and queued packets are closed.
- **Problem** A `put` already wakes the only consumer, and `get` waits for it to finish before abort. I removed `notEmpty.signalAll()` from a temporary copy of `abort`. **All 11 test methods** in this class still passed.
- **Fix** Keep the packet-disposal assertions. Start a separate take on an empty queue, confirm it is waiting and use abort as its only signal. Require completion before the take’s own timeout.
- **If we skip it** A shutdown can leave a consumer asleep even though the queue tests are green.

### 13. A neighboring release job can satisfy the version-bump checks

*Mutation · Narrow the target* · [`ReleaseBumpWorkflowTest.java` L24–50](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/tooling/build-logic/src/test/java/dev/goldberry/build/version/ReleaseBumpWorkflowTest.java#L24-L50) · [`release.yml` L54–60](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/.github/workflows/release.yml#L54-L60) · [`release.yml` L99–106](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/.github/workflows/release.yml#L99-L106)

- **What this is** The release tests check when the version-bump job runs and which repository permissions it receives.
- **Problem** Removing the push-only condition and write grant from `bump` in memory left all five text predicates true. The `notes` job supplies both strings.
- **Fix** Check top-level permissions separately. Restrict job checks to the active lines of `jobs.bump` up to the next peer job. Add a negative fixture with the grants only in `notes`.
- **If we skip it** A rehearsal could propose a real bump, or the real bump could fail to push after publication.

### 14. Two shortcut tests can wait forever after draining their executor

*Trace · Fail immediately* · [`GlobalShortcutsTest.java` L177–232](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/input/global/GlobalShortcutsTest.java#L177-L232) · [`SystemGlobalShortcuts.java` L57–81](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/main/java/dev/goldberry/input/global/SystemGlobalShortcuts.java#L57-L81)

- **What this is** A test executor holds work until the test calls `runAll()`. The fake backend supplies the answer synchronously.
- **Problem** Both tests call `answer.join()` after draining the queue. If a change loses the completion, no thread remains to deliver it. Neither test has a timeout.
- **Fix** Use `answer.resultNow()` after the drain. Preserve the assertions that the answer and callbacks were absent before the drain.
- **If we skip it** A missing callback turns a deterministic assertion failure into a stalled test process.

### 15. Nine widget suites wait for guessed frame times

*Measured and traced · Replace fixed waits* · [`TestLoop.java` L35–78](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/TestLoop.java#L35-L78) · [`MenusTest.java` L226–249](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/menu/MenusTest.java#L226-L249) · [`SpellingMenuTest.java` L308–329](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/form/spelling/SpellingMenuTest.java#L308-L329)

- **What this is** `TestLoop.later` sleeps on a worker and runs a UI action in a completion stage. The [wait inventory](#widget-waits) found 135 literal delays.
- **Problem** `MenusTest` indexes the second popup after 300 ms. A busy runner can still have one popup. A thrown exception stays in a discarded future and can prevent `Goldberry.stop()`, leaving only a 20-second timeout.
- **Fix** Use the existing `TestLoop.when` to check popup count and presentation, as the spelling menu does. Advance virtual time for simulated delays. Keep a guard for genuine stalls and propagate callback failures.
- **If we skip it** Fast machines still pay the fixed waits. Slow ones can lose the original failure.

### 16. Three architecture suites import the same classes three times

*Measured and traced · Share setup* · [`BoundaryTest.java` L52–59](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/arch/BoundaryTest.java#L52-L59) · [`DeterminismTest.java` L69–76](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/arch/DeterminismTest.java#L69-L76) · [`RestyleSweepTest.java` L137–144](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/arch/RestyleSweepTest.java#L137-L144)

- **What this is** All three widget suites run the same ArchUnit import of `dev.goldberry` with test classes excluded. They then ask different questions.
- **Problem** Three separate `@BeforeAll` methods parse the same classpath. The three suite times added up to 20.9 seconds in this run, including rule evaluation.
- **Fix** Share one lazily initialized, read-only `JavaClasses` value in the test package per test JVM. Keep the 15 tests, their diagnostics and the current import filter.
- **If we skip it** Each suite pays to build another copy of the graph. The full 20.9 seconds is not a savings estimate.

### 17. Four elapsed-time checks can give credit for unrelated work

*Trace · Replace the timing assertions* · [`HeadlessBackendTest.java` L457–468](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/render/backend/headless/HeadlessBackendTest.java#L457-L468) · [`MediaPlayerTest.java` L366–384](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/MediaPlayerTest.java#L366-L384) · [`MediaPlayerTest.java` L795–813](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/MediaPlayerTest.java#L795-L813) · [`HttpIOTest.java` L316–329](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/io/HttpIOTest.java#L316-L329)

- **What this is** These tests infer waiting, playback or timeout behavior from elapsed wall time. They use lower bounds of 40, 150, 250 and 250 ms.
- **Problem** A player taking 150 ms to open and then dropping its output tail still meets the latency bound. A busy spin also satisfies the headless test’s claim that the pump slept.
- **Fix** Observe a blocked pump and its wake-up, control sink progress and check the last audible position, and keep the HTTP stall, request-offset and byte assertions. Use deadlines as hang guards. Keep real-time measurements in benchmarks.
- **If we skip it** A slow host can mask missing playback or a broken wait policy.

### 18. Density tests repeat height checks but allow the wrong selector

*Reproduced · Strengthen and consolidate* · [`DensityTest.java` L129–172](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/DensityTest.java#L129-L172) · [`DensityTest.java` L227–234](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/DensityTest.java#L227-L234) · [Original rationale](../book/src/adr/0074-density-is-a-token-swap-and-regular-is-no-stylesheet.md#L177-L179)

- **What this is** The suite requires only `:root` selectors and checks eight controls at regular and compact density.
- **Problem** The parser gave both `:root` and `.custom` a specificity of 1,024. The selector test accepts both. Meanwhile `theTwoDiffer` resolves 16 more heights already required to be 32 and 28.
- **Fix** Compare each selector with the parsed `:root` selector and require at least one. Retain both exact height checks. Fold the inequality into their diagnostics if the explicit intent in ADR-0074 needs to stay visible.
- **If we skip it** A class-specific density override can pass. The extra loop cannot detect a shared fallback that both exact checks miss.

### 19. The resize comparison accepts a lost fractional transition

*Mutation · Strengthen* · [`test_compare_resize.py` L51–54](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/tooling/tools/render/test_compare_resize.py#L51-L54)

- **What this is** The test compares two logical sizes, `5.0×5.0` and `4.9×4.9`, that both paint at 5×5 pixels.
- **Problem** It checks only that the result keys do not intersect. Returning an empty map for the fractional input still passed all four Python tests.
- **Fix** Assert the one expected transition key for each input, including the physical and logical dimensions.
- **If we skip it** Matched-size reports can silently omit fractional resize samples.

### 20. The Showcase navigation model reaches every screen factory

*Dependency trace · Pass the ordered names* · [`ShellModel.java` L8–42](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/example/src/main/java/dev/goldberry/example/model/shell/ShellModel.java#L8-L42) · [`ShellModel.java` L106–162](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/example/src/main/java/dev/goldberry/example/model/shell/ShellModel.java#L106-L162) · [`Gallery.java` L65–119](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/example/src/main/java/dev/goldberry/example/ui/gallery/Gallery.java#L65-L119) · [`ShowcaseModel.java` L44–79](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/example/src/main/java/dev/goldberry/example/model/ShowcaseModel.java#L44-L79)

- **What this is** The model asks `Gallery` to filter recent screens and step through names. The gallery also constructs the tab list and holds references to chapter constructors that consume `ShowcaseModel`.
- **Problem** Exercising navigation initializes the UI catalog. The path `ShowcaseModel → ShellModel → Gallery → ShowcaseModel` connects 53 types in one circular group. A navigation unit test cannot supply its own two-screen list.
- **Fix** Pass the home name and immutable ordered names from `Gallery.names()` where the Showcase assembles the model. Keep wraparound and history in the model, factories in the gallery, and one source of screen order. Test both directions from Home.
- **If we skip it** Adding a UI chapter changes what a model-only test loads. A catalog initialization failure can break unrelated navigation checks.

### 21. Shared chart behavior has two owners

*Dependency trace · Consolidate internally* · [`ChartParts.java` L26–32](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/main/java/dev/goldberry/widgets/data/ChartParts.java#L26-L32) · [`ChartParts.java` L95–107](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/main/java/dev/goldberry/widgets/data/ChartParts.java#L95-L107) · [`ChartPlot.java` L50–66](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/main/java/dev/goldberry/widgets/data/linechart/ChartPlot.java#L50-L66) · [`DonutChart.java` L163–175](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/main/java/dev/goldberry/widgets/data/donutchart/DonutChart.java#L163-L175) · [`module-info.java` L84–97](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/main/java/module-info.java#L84-L97)

- **What this is** Bar, area and line charts share a plot and legend. A donut chart also constructs `linechart.ChartLegend`. The shared package imports its line-chart child, which depends on the parent.
- **Problem** Adding a plot shape means updating `ChartParts.Mode`, `ChartPlot.Mode` and a switch translating the same three names. Donut bypasses the common legend construction path.
- **Fix** Use one internal representation for plot behavior and route legend creation through the existing shared chart code. Keep exported constructors and enums compatible. If shared rendering moves, `widgets.data.view` already holds shared presentation code.
- **If we skip it** Changes to one chart family require edits under another family’s name. Moving exported classes wholesale would also break application imports.

## Nice to have

### 22. Move focused tests with their subjects and narrow two implementation types

*Reproduced for 14 test moves · Align* · [`MarkdownFormatTest.java` L1–19](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/example/src/test/java/dev/goldberry/example/ui/richinput/MarkdownFormatTest.java#L1-L19) · [`MarkdownFormat.java` L15–21](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/example/src/main/java/dev/goldberry/example/ui/richinput/documents/MarkdownFormat.java#L15-L21) · [`TabPagerTest.java` L129–150](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/panel/tabs/TabPagerTest.java#L129-L150) · [`TabPager.java` L32–48](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/main/java/dev/goldberry/widgets/panel/tabs/strip/TabPager.java#L32-L48)

- **What this is** [ADR-0771](snapshot/adr/0771-java-packages-follow-implementation-responsibilities.md) places focused tests beside their subjects. The [placement review](#test-placement) separates these from integration tests.
- **Problem** A package-filtered search or test run for `example.ui.search.index` misses `FuzzyMatcherTest`. `MarkdownFormat` and `TabPager` have no production caller outside their own packages, yet tests name them from outside.
- **Fix** Start with the 14 verified moves and use the [larger package review](#packages-over-ten-types) for related groups. Make `MarkdownFormat` package-private. Keep `TabPagerTest` with the tabs integration tests, assert `isDisabled()` through `Styled` and narrow `TabPager` after checking the tab suite.
- **If we skip it** Package-level runs give an incomplete picture and the module exposes implementation types internally just for tests. Neither package needs a new module export.

### 23. Two decoder providers import their own registry for their names

*Source trace · Remove the reverse imports* · [`BuiltInDecoders.java` L35–49](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/main/java/dev/goldberry/media/decoder/BuiltInDecoders.java#L35-L49) · [`Dav1dProvider.java` L7–16](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/main/java/dev/goldberry/media/decoder/av1/Dav1dProvider.java#L7-L16) · [`OpusProvider.java` L7–16](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/main/java/dev/goldberry/media/decoder/opus/OpusProvider.java#L7-L16) · [`DecodersTest.java` L79–84](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/engine/DecodersTest.java#L79-L84) · [`DecodersTest.java` L130–135](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/engine/DecodersTest.java#L130-L135) · [`DecodersTest.java` L174–179](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/engine/DecodersTest.java#L174-L179)

- **What this is** `BuiltInDecoders` constructs its providers. The dav1d and Opus providers import that registry to return two string constants. The compiler inlines the values, so these source references are easy to miss in bytecode.
- **Problem** Three engine assertions obtain the expected dav1d label from the same constant as the implementation. Changing the name to a typo changes the expected result with it.
- **Fix** Let each provider return its own name and check the externally visible label with a literal in the engine tests. Remove the two registry constants after updating their references.
- **If we skip it** These checks cannot catch a misspelled diagnostic label, and changing a provider name requires editing its factory.

### 24. Seven tests repeat assertions already made on the same input

*Source comparison · Merge* · [Exact pairs and retained checks](#test-dispositions)

- **What this is** Five tests repeat the opening steps and assertion of a longer test in the same nested class. Two more assert a fact already required by another test using the same value or fixture.
- **Problem** For example, `layerOrder` tests one order of the same two sheets that `layerBeatsSheetOrder` exercises in both orders. The narrower method adds a second setup and a second failure for one regression.
- **Fix** Keep the stronger methods and carry over any useful display names or failure messages. The seven declarations account for 59 lines including annotations.
- **If we skip it** The suite stays correct, but failures and future fixture changes require duplicate attention. These are modest savings.

### 25. Spell declares a direct dependency for logging it does not use

*Source and bytecode trace · Remove one edge* · [`build.gradle` L22–29](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/spell/build.gradle#L22-L29) · [`module-info.java` L5–14](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/spell/src/main/java/module-info.java#L5-L14) · [`build.gradle` L60](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/build.gradle#L60) · [`module-info.java` L32](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/main/java/module-info.java#L32)

- **What this is** Spell declares `:common` in Gradle and requires it in its Java module descriptor. Its build calls this a logging dependency.
- **Problem** Neither production class uses Common or a logger. Core already exposes Common transitively, so the extra declaration adds a second route and a misleading ownership entry in the [module map](ARCHITECTURE.md#optional-modules).
- **Fix** Drop the direct Gradle and module declarations together and update that row. Verify the module-path spell service, dictionary tests and published metadata.
- **If we skip it** The declared graph overstates Spell’s needs. Removing this edge saves no runtime JAR because Core still needs Common.

## Test dispositions

**Delete** means the subject was removed. **Merge** means retain the test on the right and fold in any useful explanation from the left. **Rewrite** keeps the behavior but changes how the test proves it. No tests were edited in this audit.

| Mark | Candidate | Keep | Evidence |
|---|---|---|---|
| Delete | [`SharedJavaWorkflowTest.java` L18–87](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/tooling/build-logic/src/test/java/dev/goldberry/build/ci/SharedJavaWorkflowTest.java#L18-L87) · all four methods | The active platform workflow tests | The named workflow and scripts were deleted together. |
| Merge | [`NativeLogBridgeTest.java` L174–180](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/common/src/test/java/dev/goldberry/log/bridge/NativeLogBridgeTest.java#L174-L180) · `offByProperty` | [`NativeLogBridgeTest.java` L182–190](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/common/src/test/java/dev/goldberry/log/bridge/NativeLogBridgeTest.java#L182-L190) · `readsThePropertyAfresh` | Same false property check, then true. Keep the separate default case. |
| Merge | [`StyleResolverTest.java` L68–77](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/css/cascade/StyleResolverTest.java#L68-L77) · `layerOrder` | [`StyleResolverTest.java` L114–125](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/css/cascade/StyleResolverTest.java#L114-L125) · `layerBeatsSheetOrder` | Same button and colors, then reversed sheet order. |
| Merge | [`ModalPointerTest.java` L264–270](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/input/ModalPointerTest.java#L264-L270) · `yesWhileModal` | [`ModalPointerTest.java` L275–284](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/input/ModalPointerTest.java#L275-L284) · `noAgainWhenItGoes` | Same open state, then dismissal. Keep the clean nonmodal start. |
| Merge | [`FormTest.java` L150–162](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/form/FormTest.java#L150-L162) · `complainsOnBlur` | [`FormTest.java` L164–181](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/form/FormTest.java#L164-L181) · `livesAfterComplaining` | Same empty field and blur, then correction. |
| Merge | [`FormTest.java` L314–325](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/form/FormTest.java#L314-L325) · `checksTheUnvisited` | [`FormTest.java` L352–365](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/form/FormTest.java#L352-L365) · `resets` | Same untouched submit and invalid state, then reset. |
| Merge | [`AccessibleNameTest.java` L35–39](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/widget/attr/AccessibleNameTest.java#L35-L39) · `noneHasNoName` | [`AccessibleNameTest.java` L104–117](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/widget/attr/AccessibleNameTest.java#L104-L117) · `noneIsShared` | Same null name on `Attributes.NONE`. |
| Merge | [`ReleaseNotesTest.java` L56–60](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/tooling/build-logic/src/test/java/dev/goldberry/build/release/ReleaseNotesTest.java#L56-L60) · `notTheTemplate` | [`ReleaseNotesTest.java` L49–54](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/tooling/build-logic/src/test/java/dev/goldberry/build/release/ReleaseNotesTest.java#L49-L54) · `inOrder` | Exact section names already exclude the commented `2026.9`. |
| Rewrite | [`DensityTest.java` L160–172](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/DensityTest.java#L160-L172) · `theTwoDiffer` | [`DensityTest.java` L144–158](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/DensityTest.java#L144-L158) · both exact sizes | Fold in the diagnostic when strengthening the selector check in finding 18. Excluded from the seven merges. |

### Same bodies worth keeping

Comparing Java compiler syntax trees after normalizing whitespace found **18 groups with 50 declarations**. The comparison removed comments and kept literals and identifiers. It ignored annotations, so the second pass checked data sources, nested fixtures and provider setup. None of these groups warrants wholesale deletion.

| Cases | Groups / declarations | Disposition |
|---|---:|---|
| CSS background rejections, at-rule rejections, selector specificity, selector matches, color syntax and invalid functions | 6 / 16 | Keep the distinct parameter rows. For example, [`CssColorTest.java` L25–59](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/css/value/CssColorTest.java#L25-L59) supplies hex and RGB forms to the same assertion. |
| [`FormsModelTest.java` L27–46](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/example/src/test/java/dev/goldberry/example/model/forms/FormsModelTest.java#L27-L46) | 1 / 2 | Keep an empty value and valid numeric ports. The validation paths differ. |
| [`Dav1dDecoderTest.java` L69–83](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/decoder/av1/Dav1dDecoderTest.java#L69-L83) and [`VpxDecoderTest.java` L288–302](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/decoder/vpx/VpxDecoderTest.java#L288-L302) | 1 / 2 | Keep the flush check for both codec implementations. |
| Native audio and video decoder contracts | 10 / 30 | Share repeated steps where useful. Keep provider-specific references, availability checks, formats, tolerances and failure messages. |

### Decoder matrix

Each cell identifies a separate `flushAndSeek` test affected by finding 6. Replay links mark the three extra checks in finding 10. A dash means no affected method in this review.

| Provider | Audio warm-up | Video warm-up | Empty replay |
|---|---|---|---|
| FFmpeg CLI | [`FfmpegCliAudioDecodeTest.java` L132–156](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/ffmpegcli/FfmpegCliAudioDecodeTest.java#L132-L156) | [`FfmpegCliVideoDecodeTest.java` L113–150](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/ffmpegcli/FfmpegCliVideoDecodeTest.java#L113-L150) | [`FfmpegCliVideoDecodeTest.java` L152–169](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/ffmpegcli/FfmpegCliVideoDecodeTest.java#L152-L169) |
| GStreamer | [`GStreamerAudioDecodeTest.java` L131–155](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/platform/linux/decoder/GStreamerAudioDecodeTest.java#L131-L155) | [`GStreamerVideoDecodeTest.java` L120–157](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/platform/linux/decoder/GStreamerVideoDecodeTest.java#L120-L157) | [`GStreamerVideoDecodeTest.java` L159–175](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/platform/linux/decoder/GStreamerVideoDecodeTest.java#L159-L175) |
| Apple | [`AudioToolboxDecodeTest.java` L133–157](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/platform/macos/AudioToolboxDecodeTest.java#L133-L157) | [`VideoToolboxDecodeTest.java` L120–157](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/platform/macos/VideoToolboxDecodeTest.java#L120-L157) | — |
| Media Foundation | [`MediaFoundationAudioDecodeTest.java` L136–160](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/platform/windows/MediaFoundationAudioDecodeTest.java#L136-L160) | [`MediaFoundationVideoDecodeTest.java` L109–146](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/platform/windows/MediaFoundationVideoDecodeTest.java#L109-L146) | — |
| Vulkan | — | [`VulkanVideoDecodeTest.java` L121–157](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/platform/vulkan/VulkanVideoDecodeTest.java#L121-L157) | [`VulkanVideoDecodeTest.java` L262–279](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/platform/vulkan/VulkanVideoDecodeTest.java#L262-L279) |

### Widget waits

The first link in each row points to the first literal `later` call in that file. The nine suite times totaled **34.23 seconds** in this run. Delays can overlap or run conditionally. Their source sum measures scheduled waits, not guaranteed savings.

| Suite | Test methods in file | Literal delays | Requested ms |
|---|---:|---:|---:|
| [`MenusTest.java` L133](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/menu/MenusTest.java#L133) | 14 | 36 | 10,600 |
| [`SelectLoopTest.java` L173](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/controls/select/SelectLoopTest.java#L173) | 7 | 21 | 5,600 |
| [`SelectPopupTest.java` L136](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/controls/select/SelectPopupTest.java#L136) | 8 | 22 | 4,800 |
| [`TextFieldMenuTest.java` L126](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/form/edit/TextFieldMenuTest.java#L126) | 5 | 16 | 3,100 |
| [`ContextMenuTest.java` L114](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/menu/ContextMenuTest.java#L114) | 9 | 16 | 2,650 |
| [`TextInputPipelineTest.java` L127](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/form/textinput/TextInputPipelineTest.java#L127) | 4 | 11 | 2,000 |
| [`OpenedFromWidgetsTest.java` L123](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/OpenedFromWidgetsTest.java#L123) | 2 | 5 | 1,300 |
| [`ShownMenuTest.java` L109](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/menu/ShownMenuTest.java#L109) | 2 | 5 | 750 |
| [`UserSelectCopyTest.java` L103](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/text/UserSelectCopyTest.java#L103) | 1 | 3 | 500 |
| **Total** | **52** | **135** | **31,300** |

## Test placement

The placement check looked for a `FooTest` importing the same project’s `Foo` from a different package. It identified **57** files. I compared their compiled dependencies with their source imports and searched for external references to the proposed names. The table omits the common `dev.goldberry.` prefix.

**Move these 14 tests.** Thirteen refer only to their destination package among Goldberry packages. `MarkdownFormatTest` also uses text and renderer support. I compiled copies of all 14 tests in their destination packages, made the copied `MarkdownFormat` package-private and ran the same selection with the renderer. **118 passed before and 118 after.** The originals are unchanged.

| Current package | Destination | Test files |
|---|---|---|
| `paint` | `paint.stroke` | [`StrokeTest.java` L1](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/paint/StrokeTest.java#L1) |
| `render` | `render.model` | [`DisplayScaleTest.java` L1](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/render/DisplayScaleTest.java#L1) |
| `example.ui.gallery` | `example.ui.gallery.cards` | [`SummariesTest.java` L1](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/example/src/test/java/dev/goldberry/example/ui/gallery/SummariesTest.java#L1) |
| `example.ui.richinput` | `example.ui.richinput.documents` | [`MarkdownFormatTest.java` L1](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/example/src/test/java/dev/goldberry/example/ui/richinput/MarkdownFormatTest.java#L1) |
| `example.ui.search` | `example.ui.search.index` | [`FuzzyMatcherTest.java` L1](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/example/src/test/java/dev/goldberry/example/ui/search/FuzzyMatcherTest.java#L1) |
| `example.ui.shell` | `example.ui.shell.navigation` | [`NavHistoryTest.java` L1](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/example/src/test/java/dev/goldberry/example/ui/shell/NavHistoryTest.java#L1) |
| `media.ffm` | `media.ffm.layout` | [`LayoutCheckTest.java` L1](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/ffm/LayoutCheckTest.java#L1) · [`NativeLayoutTest.java` L1](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/ffm/NativeLayoutTest.java#L1) |
| `natives.yoga` | `natives.yoga.measure` | [`MeasureModeTest.java` L1](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/native/libgoldberry/src/test/java/dev/goldberry/natives/yoga/MeasureModeTest.java#L1) · [`MeasuredSizeTest.java` L1](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/native/libgoldberry/src/test/java/dev/goldberry/natives/yoga/MeasuredSizeTest.java#L1) |
| `natives.yoga` | `natives.yoga.style` | [`StyleLengthTest.java` L1](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/native/libgoldberry/src/test/java/dev/goldberry/natives/yoga/StyleLengthTest.java#L1) |
| `vector.thorvg` | `vector.thorvg.library` | [`BuildPropertiesTest.java` L1](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/vector/src/test/java/dev/goldberry/vector/thorvg/BuildPropertiesTest.java#L1) |
| `widgets.panel.list` | `widgets.panel.list.measure` | [`BuiltRunsTest.java` L1](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/panel/list/BuiltRunsTest.java#L1) · [`MeasuredWindowTest.java` L1](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/panel/list/MeasuredWindowTest.java#L1) |

**Move six more with their groups.** The [package trial](#proposed-test-moves) checked `StyleScopeTest`, `SdlClipboardTest` and `SdlTrayTest` with their collaborators, plus `EntitiesTest`, `MarkedRunsTest` and `MarkedWriterTest` with the document tests. Cross-package access worked. The live tray cases remain open.

**Keep 24 in place for now.** These use at least one other type in the current package. A name match alone would move tests away from their collaborators, such as `GStreamerTest` from `GstVideoDecoder` or `FormTest` from `Validator`. **Review 13 individually.** They use other packages and were outside the relocation trial. No production rename follows from either list.

| Project | Keep with current collaborators | Review scope before moving |
|---|---|---|
| `core` | [ClipboardTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/render/ClipboardTest.java) · [ContextMenuOwnerTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/ContextMenuOwnerTest.java) · [CurrentColourTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/css/CurrentColourTest.java) · [CursorTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/input/CursorTest.java) · [FileDropTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/FileDropTest.java) · [GlobalKeywordTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/css/GlobalKeywordTest.java) · [HeadlessClipboardTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/render/HeadlessClipboardTest.java) · [SystemThemeTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/SystemThemeTest.java) · [TextDropTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/TextDropTest.java) · [UnicodeBidiTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/css/UnicodeBidiTest.java) | — |
| `example` | [ClipboardCardTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/example/src/test/java/dev/goldberry/example/ui/richinput/ClipboardCardTest.java) · [ConvertCardTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/example/src/test/java/dev/goldberry/example/ui/richinput/ConvertCardTest.java) · [DragOutCardTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/example/src/test/java/dev/goldberry/example/ui/input/DragOutCardTest.java) · [FileDialogsCardTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/example/src/test/java/dev/goldberry/example/ui/windows/FileDialogsCardTest.java) · [ShowcaseActionsTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/example/src/test/java/dev/goldberry/example/ShowcaseActionsTest.java) | [SearchIndexTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/example/src/test/java/dev/goldberry/example/ui/search/SearchIndexTest.java) · [SearchRankingTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/example/src/test/java/dev/goldberry/example/ui/search/SearchRankingTest.java) · [ShowcaseCardTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/example/src/test/java/dev/goldberry/example/ui/gallery/ShowcaseCardTest.java) · [SidebarTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/example/src/test/java/dev/goldberry/example/ui/shell/SidebarTest.java) · [StickyCardTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/example/src/test/java/dev/goldberry/example/ui/drawing/StickyCardTest.java) |
| `native/libgoldberry` | — | [YogaEnumTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/native/libgoldberry/src/test/java/dev/goldberry/natives/yoga/YogaEnumTest.java) |
| `optional/camera` | — | [BgraPoolTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/camera/src/test/java/dev/goldberry/camera/backend/BgraPoolTest.java) · [PlanePoolTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/camera/src/test/java/dev/goldberry/camera/backend/PlanePoolTest.java) |
| `optional/html` | — | [DocumentHyphensTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/html/src/test/java/dev/goldberry/content/select/DocumentHyphensTest.java) |
| `optional/media` | [GStreamerTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/platform/linux/decoder/GStreamerTest.java) · [NativeStructsTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/ffm/NativeStructsTest.java) · [WindowsBindingsTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/platform/windows/ffm/WindowsBindingsTest.java) | [LinuxBindingsTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/platform/linux/LinuxBindingsTest.java) |
| `optional/vector` | [SvgTextTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/vector/src/test/java/dev/goldberry/vector/SvgTextTest.java) | [VectorPlatformTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/vector/src/test/java/dev/goldberry/vector/thorvg/VectorPlatformTest.java) |
| `widgets` | [FormTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/form/FormTest.java) · [TabPagerTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/panel/tabs/TabPagerTest.java) · [TimeColumnsTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/form/timepicker/TimeColumnsTest.java) · [TourTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/overlay/tour/layer/TourTest.java) · [WidgetCatalogTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/WidgetCatalogTest.java) | [ImagePaintTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/core/image/ImagePaintTest.java) · [PlotGeometryTest](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/data/linechart/PlotGeometryTest.java) |

## Packages over ten types

**Keep the public names. Move decoder selection and frame composition to existing internal packages.** Most of the useful splits are in the tests. The test plan below moves 68 test classes and four helpers from 15 packages. Five destinations would be new test-only packages. All the other destinations already exist in production or tests.

I used [ADR-0771](snapshot/adr/0771-java-packages-follow-implementation-responsibilities.md) to decide what belongs together. Ten is the review threshold. A move needs a clear owner and a benefit worth its access and compatibility costs. Java subpackages have no special access to their parent.

| Directly declared in one source set | Production | Tests |
|---|---:|---:|
| Packages with more than ten ordinary `class` declarations | 6 | 23 |
| Packages with more than ten top-level types, also counting records, enums and interfaces | 22 | 24 |
| Top-level types in the larger selection | 375 | 433 |
| Packages with proposed moves | 2 | 15 |

Counts exclude subpackages, nested declarations, descriptors and generated catalogs. No other source set independently crossed the threshold. Eight package names appear in both tables. Pooling all source sets would add 74 other names, such as `camera` with ten production types and four test types. Those do not have an oversized source directory. The tables use names relative to `dev.goldberry`. **Classes** counts ordinary class declarations only.

### Two production moves

1. **Move `media.engine.Decoders` to `media.decoder` first.** [Provider ordering](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/main/java/dev/goldberry/media/engine/Decoders.java#L78-L114) already depends on `BuiltInDecoders` and is shared by the playback workers and [standalone animation](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/main/java/dev/goldberry/media/VideoAnimation.java#L267-L294). Neither package is exported. Move `DecodersTest` with it, preserve package access to `ordered`, update the worker, playback, animation and `MediaPictureCapTest` imports, and revise the decoder package description. The engine goes from **12 to 11**, the decoder package from **1 to 2**. The [sanitizer filter](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/build.gradle#L605-L615) will pick up the moved test.
2. **Move `GpuLayers` from the root to `frame` when working on presentation.** The [merge algorithm](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/main/java/dev/goldberry/GpuLayers.java#L27-L75) operates on damage and placements. [Window](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/main/java/dev/goldberry/Window.java#L1109) is its sole production caller. Put it beside `FrameSequence` and `DragGhost`, move `GpuLayersTest` and update the [package description](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/main/java/dev/goldberry/frame/package-info.java#L1-L12). The class and `merge` must become public inside this unexported package. The root goes from **20 to 19**, `frame` from **2 to 3**. This is lower priority because it widens access within Core for one caller.

**What changes in the graph.** Recompiling both complete modules preserved all 4,701 project type references originating in Core and Media after translating the two names. The package graph gained four directed pairs, `frame → render` and `media.decoder → media`, `media.container` and `log`. The same 38 circular groups retained the same members. These moves clarify ownership. They do not remove a dependency cycle.

### All 22 production packages

Of these packages, 18 are exported without restriction. Three native packages, `natives.blend2d`, `natives.sdl.gpu` and `natives.desktop.shortcuts`, have qualified exports to specific modules. Only `media.engine` is internal. The last column explains the decision at the audited revision.

| Package | Types | Classes | Public types | Decision and reason |
|---|---:|---:|---:|---|
| [`gpu`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/gpu/src/main/java/dev/goldberry/gpu) | 55 | 19 | 52 | **Keep.** 52 public types. `FrameCompletion`, `SharedFence` and `TransferState` share fence lifetime with the frame and readbacks. Moving the public texture or pipeline families would break client imports. |
| [`markdown.model`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/html/src/main/java/dev/goldberry/markdown/model) | 30 | 1 | 30 | **Keep.** All 30 are public. Splitting the sealed Markdown node family by block and inline syntax would force clients to change imports and pattern matches. |
| [`paint`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/main/java/dev/goldberry/paint) | 23 | 15 | 15 | **Keep.** `Arc` and `RoundRect` call package-private `Path.replayInto(BlendPath)`. Moving them to exported `paint.geom` would put pressure on a native boundary. Keep frame-free algorithms in the existing geometry, border and shadow packages. |
| [`dev.goldberry`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/main/java/dev/goldberry) | 20 | 14 | 11 | **Move one.** `GpuLayers` merges the previous and newly painted placements. Put it in `frame`. Keep `Launcher`, `HostedWindow`, `Window` and their package-private runtime together. |
| [`gpu.raytrace`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/gpu/src/main/java/dev/goldberry/gpu/raytrace) | 18 | 6 | 18 | **Keep.** All 18 are public scene, query and result types. Traversal, compute and Vulkan implementations already sit below them. |
| [`media`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/main/java/dev/goldberry/media) | 18 | 5 | 17 | **Keep.** 17 public types describe playback and status. The only hidden helper, `BytesIO`, adapts the bytes consumed by `VideoAnimation`. A separate package would need wider access for one caller. |
| [`media.codec`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/main/java/dev/goldberry/media/codec) | 17 | 2 | 17 | **Keep.** All 17 form the codec extension contract. Providers need the same packets, requests, frames and result types. Keep implementations under `media.decoder`. |
| [`layout`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/main/java/dev/goldberry/layout) | 16 | 0 | 16 | **Keep.** Ten enums, four records and two interfaces are public. They are the shared vocabulary for layout and measurement. |
| [`natives.blend2d`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/native/libgoldberry/src/main/java/dev/goldberry/natives/blend2d) | 15 | 14 | 10 | **Keep.** Five hidden `Blend2d…` bindings serve the adjacent `Blend…` wrappers. The low-level call tables already live in `blend2d.calls`. The surface test protects this separation. |
| [`natives.sdl.gpu`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/native/libgoldberry/src/main/java/dev/goldberry/natives/sdl/gpu) | 15 | 13 | 14 | **Keep.** The device, command buffer and resources share package-private `GpuCalls` and resource constructors. Pipeline, sampler and texture descriptions already have subpackages. |
| [`css`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/main/java/dev/goldberry/css) | 14 | 1 | 13 | **Keep.** `FontValues` is the only hidden helper. It computes values for `ComputedStyle`. Parsing, selectors and cascade rules already live separately. |
| [`media.view`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/main/java/dev/goldberry/media/view) | 14 | 6 | 7 | **Keep.** Seven hidden collaborators share the widgets’ state and drawing. `PictureView` and `VideoSurface` both need `PlanesOnCpu`. Preserve the `MediaStyles` resource anchor and module opening. |
| [`widgets.data`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/main/java/dev/goldberry/widgets/data) | 14 | 3 | 14 | **Keep public names.** All 14 are public. Use `widgets.data.view` for shared rendering work from finding 21. A move of `ChartSpec`, `Series` or `ChartParts` would break users. |
| [`css.value`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/main/java/dev/goldberry/css/value) | 13 | 5 | 11 | **Keep.** `Oklch` shares `Interpolate` with `Affine` and `Shadow`. Moving the color helper alone would expose the interpolation helper across packages. |
| [`text.flow`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/main/java/dev/goldberry/text/flow) | 13 | 0 | 13 | **Keep.** The ten enums and three records are a public family describing wrapping, whitespace, decoration and alignment. `TextFlow` ties the choices together. |
| [`image`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/main/java/dev/goldberry/image) | 12 | 6 | 10 | **Keep.** `Image` and `ImageFormat` hide `Decoding` and `SvgSniff`. Format-specific implementations already have homes such as `image.gif` and `image.png`. |
| [`media.engine`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/main/java/dev/goldberry/media/engine) | 12 | 12 | 2 | **Move one.** `Decoders` chooses providers for playback and standalone animation. Put it beside `BuiltInDecoders`. Leave workers, queues, clocks and seek state with `Playback`. |
| [`natives.desktop.shortcuts`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/native/libgoldberry/src/main/java/dev/goldberry/natives/desktop/shortcuts) | 12 | 7 | 7 | **Keep.** A platform subpackage for four implementations and three helpers would point back to `HotkeyBackend`, whose factory already constructs them. `ForeignSurface` also names four holders by string. |
| [`media.io`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/main/java/dev/goldberry/media/io) | 11 | 7 | 9 | **Keep.** `IcyStream` and `ReadAheadCache` have one production caller, `HttpIO`. Isolating them would widen access while leaving the public HTTP implementation in place. |
| [`natives.sdl.desktop`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/native/libgoldberry/src/main/java/dev/goldberry/natives/sdl/desktop) | 11 | 3 | 11 | **Keep.** All 11 cursor, tray, clipboard and system types are exported. The native call tables already live in `desktop.calls`. Preserve the published names. |
| [`text.font`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/main/java/dev/goldberry/text/font) | 11 | 6 | 11 | **Keep.** All 11 are public font, source and coverage types. Font table parsing is already isolated in `text.font.sfnt`. |
| [`text.mark`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/main/java/dev/goldberry/text/mark) | 11 | 2 | 10 | **Keep.** `MarkedText` owns the only package-private helper, `MarkList`. Keep its edits, ranges and validation behind the public value. |

Two examples explain the exceptions. [Path.replayInto](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/main/java/dev/goldberry/paint/Path.java#L416-L422) accepts a native path and deliberately has package access. [ForeignSurface](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/native/libgoldberry/src/main/java/dev/goldberry/natives/metadata/ForeignSurface.java#L124-L134) carries class names that an import-only refactor would miss.

### All 24 test packages

The **before → after** counts apply just the moves in this section. They exclude the proposed deletions and unrelated moves elsewhere in the report. No destination grows past nine test types. The source package links open the original directory.

| Test package | Types before → after | Classes before | Recommendation |
|---|---:|---:|---|
| [`dev.goldberry`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry) | 48 → 47 | 48 | Follow the production move. Window and launcher tests need access to package-private lifecycle state. |
| [`paint`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/paint) | 34 → 26 | 34 | Use existing packages for border, stroke and shadow behavior. Keep native frame and path access with the owning types. |
| [`css`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/css) | 29 → 22 | 29 | Group font properties and CSS longhands. Keep `FontFaceTest` at its relative `fontface/faces.css` anchor. |
| [`widget`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/widget) | 24 → 18 | 24 | Group restyling and selector behavior with `StyleScope`. Keep element lifecycle tests by the element tree. |
| [`input`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/input) | 23 → 19 | 23 | Group focus routing scenarios. Keep the focused `FocusScopeTest` beside `FocusScope`. |
| [`example`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/example/src/test/java/dev/goldberry/example) | 20 → 17 | 20 | Separate resource and module checks from screen behavior. Keep the project working directory. |
| [`natives.sdl`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/native/libgoldberry/src/test/java/dev/goldberry/natives/sdl) | 20 → 14 | 19 | Move the tray requirement and first-thread subclass with the tests. Preserve the GPU tag and OS checks. |
| [`paint.tree`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/paint/tree) | 20 → 15 | 20 | Group compositing scenarios. Leave the direct `BackdropRegion` and `ShrinkToFit` checks in place. |
| [`widgets`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets) | 18 → 12 | 18 | Group theme, contrast and sizing checks. Keep the focused `DensityTest` beside `Density`. |
| [`media`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media) | 17 | 17 | **Keep.** Keep relative `fixtures/` lookups and shared playback fixtures intact. Moving video tests alone changes resource resolution. |
| [`text`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/text) | 15 → 10 | 15 | Group paragraph layout and wrapping behavior with the flow types. Keep caret, fallback and cache tests by `Paragraph`. |
| [`text.font`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/text/font) | 15 | 15 | **Keep.** Keep font coverage, fallback and stand-in face support together. Several checks rely on package access. |
| [`example.ui.richinput`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/example/src/test/java/dev/goldberry/example/ui/richinput) | 14 → 10 | 14 | Move the four document checks. The mounted cards still share `CardSession` with the chapter. |
| [`vector`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/vector/src/test/java/dev/goldberry/vector) | 14 | 14 | **Keep.** Keep the SVG suite’s publication selectors and pixel helpers intact. A move requires updating Gradle and the publication workflow together. |
| [`widgets.data`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/data) | 14 → 7 | 14 | Group common chart rendering checks in `view`. Keep the shared `ChartFrame` where the other chart tests can use it. |
| [`natives`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/native/libgoldberry/src/test/java/dev/goldberry/natives) | 13 → 10 | 13 | Group compiled-surface tests with the metadata checks. Preserve sibling `main` and `test` class directories. |
| [`natives.webview`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/native/libgoldberry/src/test/java/dev/goldberry/natives/webview) | 13 → 7 | 12 | Keep each child launcher and its probe together. Move all six only with the display-backed verification in finding 5. |
| [`widgets.menu`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/test/java/dev/goldberry/widgets/menu) | 13 | 13 | **Keep.** Keep `MenuBarTest` beside the public type. Item layout and menu tests share package-private behavior such as `Item.reservingLead`. |
| [`html.litehtml`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/html/src/test/java/dev/goldberry/html/litehtml) | 12 | 12 | **Keep.** Keep the retained-document tests with their local probe and package-private native entry points. |
| [`render.backend.sdl3`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/render/backend/sdl3) | 12 | 12 | **Keep.** Keep event, popup and drag tests beside the SDL backend hooks that they exercise. |
| [`weaver.models`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/native/weaver/src/test/java/dev/goldberry/weaver/models) | 12 | 9 | **Keep.** These 12 types are weaving fixtures. Tests assert binary names, including `dev/goldberry/weaver/models/Attributed`. |
| [`media.engine`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/test/java/dev/goldberry/media/engine) | 11 → 10 | 11 | Follow `Decoders` so the test retains access to `ordered`. Leave the queue tests and `FakePlaneStore` together. |
| [`natives.blend2d`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/native/libgoldberry/src/test/java/dev/goldberry/natives/blend2d) | 11 | 11 | **Keep.** Keep the wrapper tests by the hidden classes they deliberately exercise, including `Blend2dImage` and `Blend2dContext`. |
| [`text.edit`](https://github.com/DigitalSmile/goldberry/tree/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/test/java/dev/goldberry/text/edit) | 11 | 11 | **Keep.** Keep the editor’s caret, history, preedit and scrolling checks with their single owner. |

### Proposed test moves

Each row lists the exact top-level names. The final count is for the destination’s test sources. A ★ marks a new test-only package. `GpuLayersTest` and `DecodersTest` move only with their production subjects. The tray and WebView moves still need live verification.

| From | Destination | Final count | Types to move |
|---|---|---:|---|
| `dev.goldberry` | `frame` | 2 | `GpuLayersTest` |
| `paint` | `paint.stroke` | 2 | `StrokeTest`, `DashRenderingTest` |
| `paint` | `paint.shadow` | 5 | `ShadowPaintTest`, `TextShadowPaintTest` |
| `paint` | `paint.border` | 5 | `BorderPaintTest`, `BorderStylePaintTest`, `CornerPaintTest`, `EllipticalCornersPaintTest` |
| `css` | `css.text` | 4 | `FontFeatureValuesTest`, `FontVariationValuesTest`, `TextScaleTest` |
| `css` | `css.property` | 6 | `BorderLonghandsTest`, `FlexAndGapShorthandTest`, `MarginStyleTest`, `TransitionLonghandsTest` |
| `widget` | `widget.style` | 6 | `ContainerRestyleTest`, `CustomPropertiesCacheTest`, `FilteredSiblingsTest`, `SiblingAndHasRestyleTest`, `StyleIdentityTest`, `StyleScopeTest` |
| `input` | `input.focus` ★ | 4 | `FocusNameScopeTest`, `FocusTrapTest`, `FocusWithinTest`, `UnmountedFocusTest` |
| `example` | `example.packaging` ★ | 3 | `DeclaredResourcesTest`, `OpenResourcePackagesTest`, `SplitPackageTest` |
| `natives.sdl` | `natives.sdl.desktop` | 9 | `SdlClipboardTest`, `SdlTrayFirstThreadTest`, `SdlTrayLiveTest`, `SdlTrayTest`, `TrayRequirement`, `TrayRequirementTest` |
| `paint.tree` | `paint.tree.compositing` ★ | 5 | `BackdropFilterPaintTest`, `CompositingPaintTest`, `FilterPaintTest`, `GpuLayerPaintTest`, `ElevationTest` |
| `widgets` | `widgets.theme` ★ | 6 | `BackdropContrastTest`, `ContrastTest`, `DensityGoldenTest`, `TextScaleLayoutTest`, `TokenClosureTest`, `TooltipMetricsTest` |
| `text` | `text.flow` | 7 | `JustifyTest`, `LineClampTest`, `ParagraphFlowTest`, `ParagraphHyphenationTest`, `ParagraphWordBreakTest` |
| `example.ui.richinput` | `example.ui.richinput.documents` | 4 | `EntitiesTest`, `MarkdownFormatTest`, `MarkedRunsTest`, `MarkedWriterTest` |
| `widgets.data` | `widgets.data.view` | 7 | `ChartAxisTest`, `ChartCurveTest`, `ChartFillTest`, `ChartGapsTest`, `ChartInputTest`, `ChartLogTest`, `ChartsGoldenTest` |
| `natives` | `natives.metadata` | 6 | `CompiledClassesTest`, `ExportedSurfaceTest`, `HolderShapeTest` |
| `natives.webview` | `natives.webview.process` ★ | 6 | `WebviewExitProbe`, `WebviewExitTest`, `WebviewInitProbe`, `WebviewInitTest`, `WebviewSignInProbe`, `WebviewSignInTest` |
| `media.engine` | `media.decoder` | 2 | `DecodersTest` |

**Evidence and limits.** I compiled the proposed files in isolated copies and ran the same selected cases before and after, including `MediaPictureCapTest`. Both runs found **470 cases, 461 passed, nine aborted on assumptions and zero failed**. I compared individual JUnit results after translating the class names. The original and moved versions had identical results. Six live tray cases and three WebView cases needed a desktop. The GPU-tagged first-thread subclass was compiled and excluded from both normal runs. See [verification](verification.md#package-size-review) for the setup and outstanding checks.

**Overlap with finding 22.** `StrokeTest` and `MarkdownFormatTest` also appear in the original 14-file trial. Count them once. Taken together, the two trials cover **80 distinct test classes and four support types** proposed for relocation. The two trial pass counts overlap too.

## Dependency map

I grouped compiled references by top-level type, package and Java project. A **circular group** is a maximal set of at least two members where each can reach every other through dependencies. A ten-member group counts once. Each pair is counted once per direction. Both endpoints must belong to the production source inventory.

| Level | Members | Directed pairs | Circular groups | Members in groups | Largest group |
|---|---:|---:|---:|---:|---:|
| Java projects | 19 | 46 | 0 | 0 | — |
| Packages | 527 | 3,982 | 38 | 264 | 81 |
| Top-level types | 2,455 | 15,107 | 113 | 596 | 117 |

All 15 production Java module descriptors were also checked separately. The base direction remains `widgets → core → native/libgoldberry → common` with a direct `core → common` dependency. No production bytecode edge leads from these four into an optional project. No production package is shared by two projects. The [module map](ARCHITECTURE.md#2-layer-map) and [Gradle settings](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/settings.gradle) explain the packaging projects and included build.

### Where the large groups come from

| Area | What connects it | Decision |
|---|---|---|
| Core · 81 packages, largest type group 117 | [`ScalableRasters.java` L170–213](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/main/java/dev/goldberry/image/scalable/ScalableRasters.java#L170-L213) schedules work through `Goldberry`. [`GoldberryRuntime.java` L94–127](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/core/src/main/java/dev/goldberry/GoldberryRuntime.java#L94-L127) selects the SDL backend. Windows, painting and widgets connect back to the image path. | Keep the public entry points. The actionable ownership errors are the caches in findings 2–4. A cycle count alone gives no reason to add an interface to every renderer. |
| Showcase · 41 packages, largest type group 53 | The model knows the screen factories through `Gallery`. | In a graph-only experiment dropping `ShellModel` references to `Gallery` and `HomeScreen`, the largest Showcase type group fell to 10. The package group stayed at 41. Finding 20 addresses navigation only. |
| Media · 31 packages in the largest group | The player, codecs, platform providers and engine reach one another through different classes. The largest group of individual types has 14 members. | Keep decoder contracts independent of provider-specific test loops. Findings 6, 9, 10 and 23 show where checks or ownership need to change. |
| Native · 22 packages in the largest group | Handles, call tables and layout definitions point to one another. [`WindowsBindings.java` L22–31](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/optional/media/src/main/java/dev/goldberry/media/platform/windows/WindowsBindings.java#L22-L31) in Media illustrates why the parent package can matter. | Keep the native boundary. In particular, moving the Windows scan root down into `ffm` would lose the parent’s `Com` holder. |
| GPU and Markdown | `gpu` has 55 top-level types. The largest GPU type group has 23 members including device-owned resources. The 29-type Markdown model group includes sealed parents and their permitted implementations. | Keep the existing public families. Splitting by file count would put resource ownership or language-enforced relationships across more packages. |
| Widgets | The largest package group joins `data`, `linechart`, `linechart.geometry`, `plot` and `view`. Another pair connects [`FormAccess.java` L6–34](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/main/java/dev/goldberry/widgets/form/form/FormAccess.java#L6-L34) and [`Validated.java` L3–15](https://github.com/DigitalSmile/goldberry/blob/73c9bf849045643bf1dcf424b3f58ae2ffe6de31/widgets/src/main/java/dev/goldberry/widgets/form/field/Validated.java#L3-L15). | Address the chart ownership in finding 21. Keep the narrow form contracts. They allow registration and validation while `FormState` stays package-private. |

### Inventory by project

The last two columns count circular groups and give the size of the largest group in parentheses. Test methods are declarations, before parameter expansion and dynamic test generation. Test files include support classes.

| Project | Main Java files | Packages | Types | Test files | Test methods | Package groups | Type groups |
|---|---:|---:|---:|---:|---:|---:|---:|
| `common` | 8 | 2 | 5 | 5 | 38 | 0 | 0 |
| `core` | 717 | 115 | 601 | 474 | 4,229 | 3 (81) | 23 (117) |
| `example` | 360 | 69 | 290 | 166 | 688 | 1 (41) | 1 (53) |
| `native/gradle-plugin` | 28 | 5 | 23 | 10 | 51 | 0 | 1 (2) |
| `native/libgoldberry` | 425 | 76 | 348 | 136 | 725 | 5 (22) | 10 (20) |
| `native/weaver` | 5 | 1 | 4 | 22 | 118 | 0 | 0 |
| `optional/camera` | 38 | 6 | 31 | 15 | 62 | 1 (3) | 2 (3) |
| `optional/emoji` | 3 | 1 | 1 | 3 | 20 | 0 | 0 |
| `optional/gpu` | 167 | 19 | 147 | 64 | 401 | 2 (7) | 6 (23) |
| `optional/html` | 120 | 20 | 99 | 46 | 464 | 1 (2) | 4 (29) |
| `optional/math` | 12 | 5 | 6 | 3 | 14 | 0 | 0 |
| `optional/media` | 382 | 60 | 321 | 191 | 1,028 | 6 (31) | 13 (14) |
| `optional/mic` | 47 | 6 | 40 | 24 | 87 | 0 | 0 |
| `optional/plot` | 36 | 10 | 25 | 8 | 43 | 2 (2) | 0 |
| `optional/spell` | 4 | 1 | 2 | 1 | 11 | 0 | 0 |
| `optional/vector` | 42 | 9 | 32 | 35 | 129 | 3 (3) | 2 (4) |
| `tooling/assets` | 14 | 3 | 11 | 9 | 89 | 0 | 0 |
| `tooling/build-logic` | 38 | 13 | 25 | 52 | 334 | 0 | 0 |
| `widgets` | 551 | 106 | 444 | 290 | 2,859 | 14 (5) | 51 (5) |
| **Total** | **2,997** | **527** | **2,455** | **1,554** | **11,390** | **38 (81)** | **113 (117)** |

## Checks and limits

The [verification entry](verification.md#test-and-dependency-audit) records the commands and the remaining checks. This report extends the usual 20-item list to retain all 25 findings for the requested unrestricted review.

| Check | Outcome |
|---|---|
| Java source census | Parsed every file from `git ls-files '*.java'` with the JDK 25 compiler. The 4,612 files contain 551 distinct package names and 8,202 named type declarations including nested and local types. No declared package disagreed with its source path and no top-level type disagreed with its filename. |
| Tests and fixtures | 1,423 ordinary test-source files declare 10,869 `@Test` methods, 499 parameterized tests, 11 properties, 10 factories and one jqwik example. The remaining 131 files support the tests. The nested counter fixture adds one separate `HelloTest`. |
| Other Java sources | The census also includes 21 test-fixture files, five files in the embedded counter project, three classifier-probe files, 31 benchmark files and one JMH file. The 59 JUnit benchmark methods stay outside the ordinary count. |
| Dependency check | Used `jdeps -verbose:class -filter:none` and `--api-only` on all 19 main outputs and checked test bytecode separately. Matched all 2,455 production types to compiled classes. Folded nested classes into their outer owner, excluded self-edges and nine generated catalogs, and checked source imports for inlined constants. |
| Ordinary Gradle and included build | First pass with existing default libraries had six failures. The Media library reported dav1d 1.5.4 instead of 1.5.5 and the Vector cubic-subdivision pixel differed. Both full suites passed with the documented libraries. Five initially up-to-date suites were explicitly rerun. Only finding 1 remains red. |
| Additional lanes | Media without GPU had 1,338 passes and 98 skips. On Linux software Vulkan the native GPU launcher reported 40 successful of 48 found, the optional GPU launcher 186 of 187. Both reported zero failures. The other cases were skipped, aborted or never started. |
| Outside Java | Node ran all 30 site and guide tests. Python ran all four resize tests. Both passed. The build-logic suite covered repository, release and workflow checks. |
| Documentation | The report’s local paths, headings, line ranges and inventory totals checked out. The repository-wide Markdown check flagged only an existing extra blank line at the end of [the plugin plan](gradle-plugin-building-plan.md#L1776-L1777). |
| Review method | Used CodeGraph, the repository’s architecture and test guidance, Ponytail audit and [Uncle Bob’s `ub-mode`](https://github.com/unclebob/ub-mode/blob/3da62bf3fcfd2034de41f30d920d2739e566171f/SKILL.md) loaded for this run. Inventoried first, compared test behavior, mapped dependencies, checked callers, then tried small counterexamples and package moves in isolated copies. |

### How to verify a cleanup

1. Run `:build-logic:test` without exclusions. After retiring the four obsolete checks, all remaining checks should pass. Keep history of the trial and its results.
2. Protect the image fixes with tests for two loaders, one canceled waiter, a successful subsequent load, and byte mutations through both public entry points.
3. Run the queue and decoder checks with a delayed worker, a missing abort signal, an early end and an empty replay. Each negative case should fail with a specific assertion before the outer timeout.
4. Apply test moves independently from behavior changes. Check package filters, resource lookup, published exports, service loading and native-image metadata if any production name changes. Run the module-path launch when those boundaries change.
5. Before pruning more tests, verify the aggregate with a line covered only in each binding mode. Keep both modes, the no-GPU run, decoder providers and platform layout probes.

**Verdict:** Retire the obsolete CI class first. Fix image ownership and bound the failure paths before spending time on cosmetic package changes.

**Lean:** −146 test lines and −1 direct project dependency possible. The line count is the 87-line retired class plus the seven narrower declarations. It excludes further consolidation, replacement assertions and whitespace. No external library goes away.

**Not checked:** The census was repository-wide. Detailed source reading and fault injection focused on the listed paths. I did not read every method individually, run the full woven, sanitizer, hardware, live desktop, macOS, Windows or ARM suites, or rebuild native classifiers. Bytecode cannot show every reflective, service, KDL or native call. The standalone Crapper, Dryer and Mutator programs were unavailable locally. The checks used compiler trees, JaCoCo, dependency analysis and targeted mutations. No repository-wide mutation score or complexity threshold is claimed.

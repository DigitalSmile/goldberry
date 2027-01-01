# Media frame preparation checks

2026-12-28, Linux x64, Temurin 25.0.5.1+2, Gradle 9.9.3. Checked the
[4K benchmark repair](verification.md#4k-media-frame-preparation) at
`80d8f4277` with the installed renderer and Media library.
[Frame contract](goldberry-media.md#5-extensibility-bring-your-own-codec)
· [GPU comparison](verification.md#media-gpu-parity-on-linux)

**The five formats took the expected paths.** Checked the output of
[PlaneCopyBenchmark](../optional/media/src/benchmark/java/dev/goldberry/media/engine/PlaneCopyBenchmark.java)
for one 3840×2160 row per format. NV12, I420, P010 and I010 ran both
tight and 32-byte padded plane copies plus BGRA conversion. I420A ran
only the conversion. The queue hands out a converted picture for alpha
even when the player requests planes. Concurrent builds made this a
functional check. The earlier measurements remain the timing record.

The [capture sample](../example/src/main/java/dev/goldberry/example/capture/PictureCopies.java)
already handles both forms and preserves opacity when copying BGRA.
After updating the frame and player contracts, compilation, Spotless
and Javadoc passed. Checked the generated links for I420A and the
renderer example.

## Installed libraries

```bash
media="$PWD/optional/media/build/media-natives/linux-x64/install/lib"
native="$PWD/native/libgoldberry/build/native/linux-x64/install/lib/libgoldberry.so"
opts=(--offline --max-workers=2 -Pgoldberry.skipNative=true
      -Dgoldberry.native.library="$native" -Pgoldberry.media.libdir="$media"
      -Pgoldberry.media.required=true -Pgoldberry.platform.required=true)
SDL_VIDEO_DRIVER=dummy SDL_AUDIO_DRIVER=dummy ./gradlew "${opts[@]}" --continue \
    :optional:media:test --rerun :optional:media:testWithoutGpu --rerun \
    :optional:media:testNativesJar --rerun :optional:media:spotlessJavaCheck :optional:media:javadoc
SDL_VIDEO_DRIVER=dummy SDL_AUDIO_DRIVER=dummy ./gradlew "${opts[@]}" :optional:media:benchmark --rerun
```

| Task | Passed | Skipped | Failed |
|---|---:|---:|---:|
| `test` | 2,137 | 60 | 0 |
| `testWithoutGpu` | 1,371 | 77 | 0 |
| `testNativesJar` | 2 | 0 | 0 |
| `benchmark` | 2 | 0 | 0 |

The ordinary run included 20 queue tests, 59 YUV conversion tests,
18 VPX tests, 37 FFmpeg CLI tests (8.0.1) and 33 GStreamer tests
(1.28.2). The two test tasks run many of the same cases. Both skipped
34 macOS and 23 Windows cases, the two [Vulkan AV1 hardware decode
checks](verification.md#vulkan-av1-hardware-decoding) and one sanitizer-only
check. The run without the GPU module also skipped 13 GPU cases and
four CMake cases. The ordinary task supplied CMake and passed those four.

CMake 4.2.3's [export check](../optional/media/src/main/cmake/check_exports.cmake)
verified all 141 symbols on the linked library and again with
`-DDUMP` from `nm -D --defined-only` on the stripped install. The latter
was 3,919,072 bytes, SHA-256 prefix `bb71ba498ce2`. The `media_layout`
probe matched the installed file and the [Linux x64 fixture](../optional/media/src/test/resources/dev/goldberry/media/ffm/media-layout-linux-x64.properties)
byte for byte.

## Offscreen presentation

```bash
for driver in lvp nvidia; do
    icd="/usr/share/vulkan/icd.d/${driver}_icd.json"
    (
        export VK_DRIVER_FILES="$icd" VK_ICD_FILENAMES="$icd"
        export SDL_VIDEO_DRIVER=offscreen SDL_AUDIO_DRIVER=dummy
        if [[ $driver == lvp ]]; then
            export GALLIVM_PERF=no_aos_sampling MESA_SHADER_CACHE_DISABLE=true
        else
            unset GALLIVM_PERF MESA_SHADER_CACHE_DISABLE
        fi
        ./gradlew "${opts[@]}" -Pgoldberry.gpu.videoDriver=offscreen \
            -Pgoldberry.gpu.required=true :optional:media:gpuTest --rerun
    )
done
```

Software lavapipe with reference filtering passed 19/19. The NVIDIA
GeForce GTX 1660 Ti with driver 610.57.04 separately passed 19/19.
Both runs included the [transparent sticker check](../optional/media/src/test/java/dev/goldberry/media/view/gpu/VideoOnGpuTest.java)
for CPU drawing over the background. These runs test presentation of
decoded pictures. AV1 hardware decoding remains open.

On NVIDIA the PQ and HLG fixtures printed raw maximum channel differences
of 19 and 14 levels. The existing HDR test applies its six-level bound
where the normalized light difference exceeds 0.004. Both passed that
comparison. No shader or tolerance changed.

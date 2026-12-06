# Encoded test clips for the platform decoders

Made by `optional/media/src/test/fixtures/make-platform-fixtures.sh` (a full FFmpeg on
the developer's machine, `brew install ffmpeg`) from synthetic signals, so every
clip is our own content and carries no third-party licence. The clips cover
patent-pool codecs through VideoToolbox and AudioToolbox, GStreamer, and Media
Foundation (ADR-0472, ADR-0489), plus VP9 and AV1 through Vulkan Video.

- **audio:** one second of a 440 Hz sine at 12000/32768, 48 kHz stereo; or six
  channels, one frequency each (200, 300, 400, 60, 500 and 600 Hz in FFmpeg's
  5.1 order: FL FR FC LFE BL BR);
- **video:** FFmpeg's `testsrc2` pattern at 25 fps.

Each video clip has a `.framemd5` beside it: the MD5 of every picture as FFmpeg's
own decoder made it, as NV12 (or P010 for 10-bit), which every platform decoder
must match byte for byte. A decoder that hands over planar I420 or I010 is
hashed as its semi-planar twin (`Fixtures.md5`).

| File | Container | Codecs | Used for |
|------|-----------|--------|----------|
| `clip-h264-high.mp4` | MP4 | H.264 High, B-frames in a pyramid, a keyframe every 10; AAC | bit-exact decode and reordering, the 160×96→160×90 crop, seeking, AAC in MP4, S8 end to end |
| `clip-h264-high.mkv` | Matroska | the same streams | reordering with no decoding times |
| `clip-h264-full-709.mp4` | MP4 | H.264, full range, BT.709 in the VUI; 0.2 s | colour from the stream |
| `clip-h264-720p.mp4` | MP4 | H.264 at 1280×720, untagged; 0.2 s | the media engine, and the BT.709 default |
| `clip-hevc.mp4` | MP4 | HEVC Main (`hvc1`), B-frames | bit-exact HEVC, S8 end to end |
| `clip-hevc-10bit.mp4` | MP4 | HEVC Main 10, BT.2020 in the VUI; 0.2 s | P010, colour from an HEVC stream |
| `clip-hevc-256.mp4` | MP4 | HEVC Main at 256×144, B-frames, closed GOPs of 10 | GPU decoders with a 144×144 floor (Vulkan Video on NVIDIA) |
| `clip-hevc-256-open.mp4` | MP4 | the same with open GOPs: CRA pictures leading RASL pictures | RASL pictures skipped after a seek onto a CRA |
| `clip-hevc-256-10bit.mp4` | MP4 | HEVC Main 10 at 256×144; 0.4 s | P010 from a GPU decoder |
| `clip-vp9-256.webm` | WebM | VP9 profile 0 at 256×144, two passes with alt-ref frames hidden in superframes, a keyframe every 10 | GPU decoders with a 128×128 floor, hashed as NV12 |
| `clip-vp9-256-10bit.webm` | WebM | VP9 profile 2 at 256×144; 0.4 s | P010 from a GPU decoder |
| `clip-av1-256.mkv` | Matroska | AV1 Main at 256×144, no film grain, a keyframe every 10 | a GPU that decodes AV1, hashed as NV12 |
| `clip-av1-256-10bit.mkv` | Matroska | 10-bit AV1 Main at 256×144, no film grain; 0.4 s | a GPU that decodes 10-bit AV1, hashed as P010 |
| `tone-aac.mkv` | Matroska | AAC | AAC configured from `CodecPrivate`; seeking |
| `tone-eac3.mp4` | MP4 | E-AC-3 | E-AC-3 |
| `tones-aac-5.1.mp4` | MP4 | AAC 5.1 | channel order |
| `tones-ac3-5.1.mkv` | Matroska | AC-3 5.1(side) | channel order |

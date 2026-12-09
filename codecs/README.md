# 5Cord codec pack

An optional download that lets 5Cord play videos Android 5 can't: HEVC/H.265, AV1, VP9,
10-bit H.264, MPEG-4/DivX, MPEG-2, ProRes, Theora, WMV/VC-1; AAC, AC-3/E-AC-3, Opus, Vorbis,
FLAC, ALAC, MP3, WMA, AMR; in MKV/WebM, MP4/MOV, AVI, FLV, MPEG-TS and OGG.

It is one library, `libfivecodec.so` (32-bit ARM, `armeabi-v7a`), made of:

| Part | Version | License |
|---|---|---|
| [FFmpeg](https://ffmpeg.org) (decoders, demuxers, swscale, swresample only) | 7.1.1 | LGPL 2.1 or later |
| [dav1d](https://code.videolan.org/videolan/dav1d) (AV1) | 1.5.1 | BSD 2-clause |
| `fivecodec.c` (the player: demux, decode, A/V sync, drawing) | this repo | same as 5Cord |

No encoders, no network code, no GPL parts (`--enable-gpl` is not used).

## How 5Cord uses it

- The pack is published on the download page as `assets/codecs/fivecodec-1-armeabi-v7a.zip`.
- 5Cord pins the SHA-256 of the zip and of the `.so` inside it (`app/src/main/java/com/fivecord/codec/Codecs.java`).
  A download that doesn't match is refused, and the installed copy is checked again before every load, so the pack is
  trusted exactly as much as the APK that pins it.
- It's only offered where the phone runs 32-bit ARM code, and only downloaded when you tap **Download codec pack**
  (in a video, or Settings → Data & Storage → Video codecs).
- Pictures are drawn straight into the video view; sound goes through an `AudioTrack` that the picture follows.

## Building it

Needs the Android NDK (27.x), `meson`, `ninja`, `make`, `curl`, `zip`.

```sh
bash codecs/build.sh /some/work/dir
```

The script downloads the FFmpeg and dav1d sources, checks their SHA-256, builds both as static libraries, links
`libfivecodec.so`, and packs `fivecodec-1-armeabi-v7a.zip` reproducibly (fixed timestamp, no extra fields). It prints
the hashes to pin in `Codecs.java`. Building the same sources with the same NDK gives the same files.

LGPL note: everything needed to rebuild the library, with your own changes to FFmpeg if you like, is here. A rebuilt
pack loads only into a 5Cord built with its hashes pinned.

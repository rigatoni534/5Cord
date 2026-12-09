5Cord codec pack
================

fivecodec-1-armeabi-v7a.zip holds libfivecodec.so, an optional library 5Cord 3.7.0 and later
downloads when you tap "Download codec pack". It plays videos Android 5 can't (HEVC, AV1, VP9,
MKV and more). 5Cord checks the SHA-256 of the zip and of the library against values built into
the app and refuses anything else. Details: codecs.json.

Made from:
  FFmpeg 7.1.1  - LGPL 2.1 or later (LICENSE-FFmpeg-LGPL-2.1.txt), decoders/demuxers only, no GPL parts
  dav1d 1.5.1   - BSD 2-clause (LICENSE-dav1d.txt)
  fivecodec.c   - 5Cord's player glue

Source and build script (reproducible): https://github.com/rigatoni534/5Cord/tree/main/codecs

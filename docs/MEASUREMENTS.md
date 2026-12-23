# Performance and Verification Measurements

Measurements are collected with the automated tests and should be extended on physical devices.

## Emulator baseline

- Device: Android Studio `Medium_Phone_API_37.0` AVD, Android 17 (API 37), x86-64, software GPU.
- Model: `app/src/main/assets/models/best.onnx` (YOLO11n, 640x640, ONNX Runtime 1.31.1 CPU, 2 intra-op threads).
- Test: `GoldenDetectorTest.detectsReferenceTurtlePhoto` on `yak-4.jpg` (2048x1536).

| Metric | Value |
| --- | --- |
| Reference confidence | 0.9177 |
| App confidence | 0.9181 |
| Box IoU vs reference | > 0.999 |
| Warm photo inference (decode + letterbox + inference + postprocess), emulator | ~738 ms |
| Golden test total (includes model load and two inferences) | ~1.6 s |

The emulator uses software rendering and is not representative of physical device CPU performance. Device
measurements for photo latency, live video analysis rate (target 2–5 analyses/s), CPU load, and a
10-minute thermal test are still required for Stage 8 acceptance on reference devices (see
[PLAN.md](PLAN.md), sections 6 and 9.4).

## Unit and instrumented test coverage

- JVM unit tests: letterbox geometry, NCHW preprocessing, YOLO decoding and NMS, coordinate
  transforms and crop bounds, live video save trigger state machine, offline video segment selector,
  URL validation and download policy, filename sanitization, publishing stub and feature flag,
  app-owned file ownership rules, and library detail ViewModel logic with fake repositories.
- Instrumented tests (emulator, API 37): golden detector comparison against reference output,
  Room insert/cascade delete, MediaStore ownership/deletion, and EXIF right-angle orientation handling.

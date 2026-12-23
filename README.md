# Turtles Android

A native Android app that finds turtles in photos and videos using a YOLO model that runs entirely on-device.

> **Status:** first version implemented. The Android app, ONNX Runtime detection core, storage and library, camera photo/video flows, gallery/URL imports, Facebook publishing stub, tests, and CI are in `app/`. Manual device and performance validation on physical reference devices is still recommended before release (see [docs/PLAN.md](docs/PLAN.md) and [docs/MEASUREMENTS.md](docs/MEASUREMENTS.md)).

## Features

| Mode | Behaviour |
| --- | --- |
| **Photo** | Takes a photo, detects turtles with the YOLO model, and saves the original photo and cropped turtle regions to the system gallery and the app library. |
| **Video** | Records video while analysing frames in parallel. When a turtle is found, saves the frame and the region containing it without interrupting the recording. Saves the recorded video when recording stops. |
| **Import** | Accepts photos and videos from the system gallery or a URL, processes them, and adds detected frames and regions to the library. |
| **Facebook** | An entry point and programmatic interface for future frame publishing. There is no implementation, Facebook SDK, token handling, or network call. |

"Library" has two levels here:

- **system gallery** — saved frames, crops, and videos are visible to other apps through `MediaStore`;
- **app library** — a screen with the processing history: sources, frames, detected regions, coordinates, and model confidence.

## Model

The app is planned to use [`models/best.onnx`](https://github.com/IAD/tao-turtles-recognition/blob/main/models/best.onnx) from the [IAD/tao-turtles-recognition](https://github.com/IAD/tao-turtles-recognition) repository.

| Parameter | Value |
| --- | --- |
| Architecture | YOLO11n |
| Classes | one class — `turtle` |
| Input | `1×3×640×640`, RGB, NCHW, values `0..1` |
| Preprocessing | aspect-preserving letterbox, padding colour `114`, bilinear resize |
| Postprocessing | confidence threshold, NMS, mapping boxes back to the original image |
| Format | ONNX, opset 17, about 10.1 MB |
| Inference | ONNX Runtime for Android, CPU, fully on-device |

The model detects **whether a turtle is present and its bounding box**. It does not identify the species or a specific individual.

The app counts a frame as containing a turtle only when at least one detection has confidence **80% or more** (`confidence >= 0.80`); lower-confidence detections are ignored and do not trigger saving, overlays, or library entries. The default is configurable through the `AppSettings`/DataStore configuration (`confidenceThreshold = 0.80`, `IoU = 0.7`); the reference model repository's original pipeline used a `0.5` confidence threshold.

The model file is included at `app/src/main/assets/models/best.onnx` with pinned source commit `1c01db6d399f6cf428afd8ef24650815cefa8ee5` and SHA-256 `0a0d4c2b1c4e131f48f639b69cca577c87affbe7e08a9ec9340c05d65d2bf2ac`. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for provenance and licensing; the license review is still required before distribution.

## How Analysis Will Work

1. A frame is oriented correctly and resized to `640×640` with letterboxing.
2. The model runs in ONNX Runtime on the CPU.
3. Results are filtered by confidence and passed through NMS.
4. Boxes are mapped back to the original frame; they drive the overlay and the turtle crop.
5. The source frame (or original photo) and crops are saved to `MediaStore`, while metadata goes into the app's local database.

### Video Mode

Running inference on every frame at 30 FPS on the CPU is not practical, so recording is designed as follows:

- video recording and frame analysis run in parallel through CameraX (`VideoCapture` + `ImageAnalysis`);
- analysis is asynchronous: only the latest frame is used and intermediate frames are dropped;
- inference frequency is capped (target: 2–5 analyses per second on a reference mid-range device);
- a single background worker runs inference so it does not compete with recording and preview for CPU;
- saving triggers once per turtle appearance: after a confirmed detection, followed by a cooldown so every frame is not saved;
- the full frame and turtle crops are saved while recording continues.

In the first version, the saved frame comes from the analysis stream (target: 720p or the highest supported resolution). If the quality proves insufficient, extracting a full-resolution frame from the finished video by timestamp can be added as a separate improvement.

If the original model is too slow on target devices, a derived lightweight version (for example, 320/416 input and/or INT8) will be considered. The original `best.onnx` remains the baseline model for photos and offline processing.

### Photo Mode and Import

- The original photo is saved without re-encoding when the source allows it; inference uses a downscaled copy to avoid running out of memory on high-resolution images.
- Crops are built from normalized coordinates relative to the original frame, taking EXIF orientation into account.
- If no turtle is found, the user sees a message and can retake the photo or save it without a crop.
- The imported source is never modified. A gallery photo is not duplicated: the library references it and only crops are saved to the gallery. A photo from a URL is saved as the full result frame. For imported videos, detected frames and crops are saved while the source video file is not copied.

## Technology Stack

- **Language and UI:** Kotlin, Jetpack Compose, Material 3
- **Camera:** CameraX (`Preview`, `ImageCapture`, `VideoCapture`, `ImageAnalysis`)
- **ML:** ONNX Runtime for Android, CPU execution provider
- **Concurrency:** Kotlin Coroutines, Flow
- **Architecture:** MVVM / UDF, Hilt, a single `:app` module organized by package
- **Data:** Room (result index), DataStore (settings)
- **Background work:** WorkManager and a foreground notification for long imports
- **Network:** OkHttp, for URL downloads only
- **Images:** Coil for previews
- **Testing:** JUnit, Compose UI Test, instrumented tests on emulators and devices

Proposed platform baseline: `minSdk 29` (Android 10); `targetSdk` and `compileSdk` will be the latest stable versions when the project is initialized. This simplifies `MediaStore` usage and modern camera APIs.

## Repository Layout

```text
.
├── README.md
├── AGENTS.md
├── THIRD_PARTY_NOTICES.md
├── docs/
│   ├── PLAN.md
│   └── MEASUREMENTS.md
├── gradle/                           # version catalog and wrapper
├── .github/workflows/ci.yml          # unit tests, lint, debug/release builds
└── app/
    ├── build.gradle.kts
    ├── schemas/                      # exported Room schema
    ├── src/main/assets/models/       # best.onnx
    ├── src/main/java/com/iad/turtles/
    │   ├── MainActivity.kt
    │   ├── core/
    │   │   ├── data/                 # Room, repositories, DataStore settings
    │   │   ├── detection/            # ONNX detector, preprocessing, postprocessing, NMS, state machines
    │   │   ├── di/                   # Hilt modules
    │   │   ├── media/                # decoding, crops, MediaStore, video frames, transforms
    │   │   ├── network/              # HTTPS URL validation and streaming download
    │   │   └── publishing/           # FramePublisher and the Facebook stub
    │   └── feature/
    │       ├── camera/               # photo/video screens, ViewModel, CameraX
    │       ├── importer/             # gallery/URL import, WorkManager, foreground notification
    │       └── library/              # library list, frame details, deletion, publishing stub
    ├── src/test/                     # JVM unit tests
    └── src/androidTest/              # golden detector, Room, MediaStore, EXIF tests
```

The import package is named `feature.importer` because `import` is a Java/Kotlin keyword.

## Build and Test

Requirements: JDK 17 and the Android SDK (compile/target SDK 37). Set `sdk.dir` in `local.properties` or `ANDROID_HOME`.

```bash
./gradlew testDebugUnitTest       # JVM unit tests
./gradlew lintDebug               # Android lint
./gradlew assembleDebug           # debug APKs (ABI splits + universal)
./gradlew assembleRelease         # minified release APKs
./gradlew connectedDebugAndroidTest  # instrumented tests on an emulator/device
```

The release build is unsigned; configure signing before distribution. When adding a URL import test, use HTTPS only, as cleartext HTTP is disabled.

## Where Results Are Stored

| Content | Location |
| --- | --- |
| Original photos, full frames, and video snapshots | `MediaStore`, `Pictures/Turtles` |
| Crops of detected turtles | `MediaStore`, `Pictures/Turtles/Crops` |
| Recorded videos | `MediaStore`, `Movies/Turtles` |
| Sources, coordinates, confidence, timestamps, publish state | Room, inside the app only |

Imported sources are not modified. A photo from the gallery stays at its original URI (the library stores the reference and the crops), a photo from a URL is saved as the full result frame, and for videos only detected frames and crops are stored without copying the video file itself.

## Permissions

| Permission | Purpose |
| --- | --- |
| `CAMERA` | Taking photos and recording video |
| `RECORD_AUDIO` | Audio in recorded videos; if denied, video is recorded without sound |
| `INTERNET` | Downloading media by URL |
| `POST_NOTIFICATIONS` | Progress of long-running processing on Android 13+ |

No storage permissions are required: media selection uses the system picker (Photo Picker with a fallback), and saving goes through `MediaStore`. No Facebook permissions are requested.

## Performance and Privacy

- All detection runs on-device; photos and videos are not sent to application servers.
- Video mode does not block the video pipeline: frames are analysed with frame skipping and a frequency cap.
- Heavy imports run in the background and can be cancelled; background work yields CPU while the camera is active.
- Targets for a reference mid-range device: photo inference under ~2 seconds, 2–5 analyses per second in video mode, no dropped frames in the recording, and no throttling over a 10-minute test. Thresholds will be refined after initial measurements.

## Stages

See [docs/PLAN.md](docs/PLAN.md) for the detailed plan with acceptance criteria, risks, and open questions.

1. Android project scaffold, dependencies, CI.
2. Detection core: ONNX Runtime, preprocessing, postprocessing, NMS, golden tests, and benchmarks.
3. Storage and library: `MediaStore`, Room, history screen.
4. Photo mode: capture, detection, saving the original and crops.
5. Video mode: recording, concurrent analysis, detection events, saving frames and crops.
6. Import: gallery and URL, photo and video processing, progress and cancellation.
7. Facebook publishing stub: interface, feature flag, and a UI entry point without an implementation.
8. Hardening: device testing, performance, memory, licensing, release build.

Estimated effort for one developer: **13–20 working days**, excluding the Facebook publishing implementation and legal license review.

## License and Third-Party Materials

The application code license has not been chosen yet.

The model and the `IAD/tao-turtles-recognition` source repository are distributed under **GPL-3.0**. The licensing terms of Ultralytics for YOLO11 and trained weights also need to be reviewed. Before releasing the app or distributing the model as part of a product, verify license compatibility. Provenance, checksums, and attribution are recorded in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). This is not legal advice.

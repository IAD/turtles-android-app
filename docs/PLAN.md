# Turtles Android Implementation Plan

**Status:** stages 1–7 implemented; stage 8 partially completed (R8 build, ABI splits, licensing notices, CI, emulator tests). Manual testing and performance/thermal validation on physical reference devices remain open.

**Related documents:** [README](../README.md).

## 1. Goal

Build a native Android app that finds turtles in photos and videos using a local YOLO model (`best.onnx` from `IAD/tao-turtles-recognition`), saves frames and cropped regions to the system gallery and the app library, supports importing media from the gallery or a URL, and includes a stub for future Facebook publishing.

## 2. Scope

### In Scope for the First Version

- Photo mode: capture, detection, saving the original photo and crops.
- Video mode: recording and concurrent real-time detection, saving the frame and crops on detection, saving the recorded video.
- Importing photos and videos from the system gallery and from URLs, with processing.
- App library: result history, frame details, detected regions, deletion of files created by the app.
- Programmatic interface and UI stub for Facebook publishing without an implementation.
- Tests, performance measurements, documentation, and a release build.

### Out of Scope for the First Version

- Real Facebook publishing, Facebook SDK, OAuth, tokens, Graph API.
- A backend, cloud storage, or synchronization.
- Turtle species identification or individual identification: the model has a single `turtle` class.
- Video recording in the background while the app is minimized or the screen is off.
- Selecting multiple files in a single import (can be added later).
- Manual editing of bounding boxes.

## 3. Baseline Decisions

| Area | Decision | Rationale |
| --- | --- | --- |
| Platform | Native Android: Kotlin, Jetpack Compose, Material 3 | Full access to CameraX, MediaStore, and ONNX Runtime |
| SDK | `minSdk 29` (Android 10); `targetSdk`/`compileSdk` follow the latest stable releases | Simplified scoped storage and modern camera/media APIs |
| Modularity | One Gradle module `:app`, organized into packages by layer and feature | Lower overhead; the detection core can be extracted into a module later |
| Model | Original `best.onnx`: YOLO11n, one class `turtle`, `640×640` input, opset 17 | Matches the requirement and the reference pipeline in the source repository |
| Inference | ONNX Runtime for Android, CPU EP, one session per app | Predictable behaviour, no dependency on NNAPI drivers |
| Camera | CameraX: `Preview` + `ImageCapture`; `Preview` + `VideoCapture` + `ImageAnalysis` | Unified lifecycle and rotation/aspect-ratio handling |
| Real-time analysis | Asynchronous analysis with frame skipping, target 2–5 inferences/s | Running inference on every frame at 30 FPS is unrealistic on CPU and overloads the device |
| Video snapshot | Taken from the analysis stream (target 720p or the highest supported resolution) | The frame and coordinates belong to the same image, and it can be saved immediately |
| Storage | `MediaStore` for media files plus Room for the index and metadata | Files are visible in the gallery and the app needs no broad storage access |
| Import | System media picker (Photo Picker with a fallback) and URL download via OkHttp | No extra storage permissions; a URL is explicit user input |
| Background work | WorkManager plus a foreground notification for long imports | Long video processing survives leaving the screen and can be cancelled |
| Facebook | `FramePublisher` interface plus a stub, flag disabled, no SDK | The capability is designed in, but there is no implementation |
| Project language | English for all project artifacts: UI strings, code, comments, documentation, commit messages, PR descriptions | A single project language across the repository |

## 4. User Flows and Rules

### 4.1. Photo Mode

1. The user opens the Camera screen in Photo mode and grants the `CAMERA` permission on first use.
2. The capture is saved to a temporary app file so the result is not lost if processing fails.
3. The photo is decoded with EXIF orientation applied; a downscaled copy is used for inference to avoid running out of memory on 12+ MP images.
4. The model finds all `turtle` objects above the confidence threshold; NMS is applied.
5. If at least one turtle is found:
   - the original JPEG is saved to `Pictures/Turtles` (copied byte-for-byte without re-encoding when possible);
   - a crop is saved to `Pictures/Turtles/Crops` for every detected turtle (tight to the box, no upscaling, clamped to the frame bounds);
   - Room records are created for the frame and detections with normalized coordinates and confidence;
   - the user sees the result with boxes and crops.
6. If no turtles are found, the user sees a "No turtle found" message and can retake the photo or save it without crops. The temporary file is kept until the user decides.
7. If processing fails, the temporary file is kept until the user decides, and the error is shown without crashing the app.

Multiple findings: by default, crops are saved for all detections in the frame, with a safety cap (initially 10–20 crops per frame, configurable).

### 4.2. Video Mode

**Starting a recording**

- `Preview`, `VideoCapture`, and `ImageAnalysis` are bound simultaneously.
- Video is written directly to `MediaStore` (`Movies/Turtles`) through `MediaStoreOutputOptions` with `IS_PENDING`.
- If `RECORD_AUDIO` is granted, the video is recorded with sound; if denied, it is recorded without sound and the user is informed clearly.
- If the device does not support the use-case combination, the app does not crash: it shows a clear message and an available fallback (for example, recording without live detection). Combination support is verified during prototyping.
- Recording runs while the app screen is active. When the app goes to the background or the screen turns off, recording is finalized cleanly; background camera recording is not part of the first version.

**Concurrent analysis**

- `ImageAnalysis` uses `STRATEGY_KEEP_ONLY_LATEST`: while inference is still running, newer frames replace older ones and no backlog builds up.
- Analysis is rate-limited (initially about 4 analyses per second, target range 2–5) and runs on a single background worker.
- Analysis frames are converted to upright orientation; the coordinate transform from `ImageProxy` to bitmap and preview coordinates lives in one testable component.
- Detection results update the overlay: a bounding box and a `turtle` label with confidence. The overlay is hidden when there are no detections.

**Save trigger**

To avoid saving every consecutive frame, a small state machine is used (a pure Kotlin class covered by unit tests):

- detection confirmation requires 2 consecutive analyses with a detection above the confidence threshold;
- after a save, a cooldown applies (initially 2 s), and re-arming requires no detections for a configured interval (initially 1.5 s);
- one trigger saves one full frame (the current upright analysis frame) to `Pictures/Turtles` and crops for the detections in that frame (limit configurable);
- Room stores a link to the current video recording, the frame timestamp, coordinates, and confidence;
- video recording continues uninterrupted.

All initial values (threshold, number of confirmations, cooldown, analysis rate, crop limit) are kept in configuration and tuned after measurements and device testing.

**Stopping a recording**

- A normal stop finalizes the video in `Movies/Turtles`.
- If no turtles were found, the video is still saved; no frames or crops are created.
- Cancelling a recording deletes the pending `MediaStore` item and temporary data.
- Video snapshots in the first version have the analysis stream resolution (target 720p). Extracting a full-resolution frame from the finalized MP4 by timestamp is a possible post-MVP improvement, not part of the MVP.

### 4.3. Import

**From the gallery**

- The system picker is used to select one photo or video (Photo Picker; on devices without it, the system document picker).
- The read permission for the URI is persisted so the library can open the source later. If access is lost, the item is shown as unavailable without crashing.
- The source file is not modified and is not copied into the gallery.

**From a URL**

- HTTPS links to an image or video are supported; cleartext HTTP is disabled by default.
- Download is streamed, with a size limit (initially 50 MB for photos, 500 MB for videos), timeouts, a bounded number of redirects, progress reporting, and cancellation.
- The file type is validated by `Content-Type` and by the actual content/decoder, not just the extension.
- The file is downloaded into a temporary cache and deleted after processing, cancellation, or failure.
- Authentication, custom headers, playlists, and streaming video are out of scope for the first version.

**Processing**

- Gallery photo: the full frame in the library references the picked URI, while crops are saved to `MediaStore`. URL photo: the downloaded file is saved as the full result frame in `Pictures/Turtles`, along with crops.
- Video (from the gallery or a URL): the source is not copied; frames are extracted for analysis (initially 1 frame per second, configurable), with the long side up to 1280–1920 px depending on codec support.
- For offline video, the best frame per turtle appearance segment (by highest confidence) and its crops are saved.
- If there are no turtles, the import finishes with a "not found" status, the source is untouched, and no results are added to the library.
- Long processing runs in WorkManager with a foreground notification, progress, and cancellation. On cancellation or failure, partially created results are deleted.

### 4.4. Facebook Publishing

- A `FramePublisher` contract is declared in the core, with a publish method for a frame/crop and a typed result.
- The only implementation is `FacebookPublisherStub`, which reports that publishing is unavailable; it is wired through DI.
- The library result card has a "Publish to Facebook" action: it is visible but does not publish anything (a disabled button labeled "Soon" or a stub message). The feature flag `facebookPublishingEnabled = false` prevents the UI from triggering real publishing until it is implemented.
- No Facebook SDK, App ID, permissions, tokens, Graph API calls, or any Facebook-related network requests are added.
- Reserved publishing-state fields in the data model do not affect any other flow.
- A unit test verifies that the stub returns the expected result and that the UI does not call it while the flag is off. A future real implementation replaces the stub without changing the UI or domain models.

## 5. Architecture

### 5.1. Packages

```text
app/src/main/java/<package>/
├── core/
│   ├── detection/   # TurtleDetector, OnnxTurtleDetector, preprocessing, postprocessing, NMS, Detection
│   ├── media/       # decoding and orientation, crops, MediaStore, video frame extraction, coordinate transforms
│   ├── data/        # Room, repositories, DataStore settings
│   ├── network/     # URL download, type and size validation
│   └── publishing/  # FramePublisher, PublishResult, FacebookPublisherStub
└── feature/
    ├── camera/      # photo/video screens and ViewModels, CameraX binding, live detection loop, overlay
    ├── importer/    # gallery picker, URL input, progress/cancellation, WorkManager jobs (`import` is a Java keyword)
    └── library/     # result list, frame details, crops, deletion, publishing stub
```

- The UI is built with Compose and `StateFlow` in ViewModels (unidirectional data flow).
- Dependencies are wired with Hilt.
- Pure logic (postprocessing, NMS, save trigger, coordinate transforms, URL validation) has no Android framework dependency and is covered by JVM unit tests.
- Settings (confidence threshold, IoU, limits, analysis rate) live in `DataStore`; the first version exposes only debug settings in the UI if needed for troubleshooting.

### 5.2. Data Model (Room)

| Entity | Main fields |
| --- | --- |
| `MediaAsset` | `id`, type (`PHOTO`/`VIDEO`), source (`CAMERA_PHOTO`, `CAMERA_VIDEO`, `GALLERY_IMPORT`, `URL_IMPORT`), `sourceUri`/`url`, `storageUri`, dimensions, duration, processing state, creation time, error |
| `SavedFrame` | `id`, `assetId`, `frameUri`, `timestampMs` (for video), width/height, original/frame flag, creation time |
| `Detection` | `id`, `savedFrameId`, `confidence`, normalized box `x1,y1,x2,y2` relative to the upright frame, `cropUri`, reserved publish state |

- Coordinates are always stored normalized to the saved upright frame, so they are independent of resolution, rotation, and letterbox transforms.
- Deleting a result from the library removes only files created by the app (`frameUri`, `cropUri`, the video recording); imported sources are never deleted.
- If a file is deleted from the gallery by another app, the record stays in the history and is shown as unavailable.

### 5.3. Threading

- **UI:** main thread only.
- **Camera / analysis:** `ImageAnalysis` invokes the analyser on a dedicated executor; only the required data is copied from `ImageProxy`, and `ImageProxy.close()` is called immediately. Inference runs through one shared execution path, and frames are never queued.
- **Inference:** one ONNX Runtime session, one executor, a bounded number of intra-op threads (initially 2, tuned by measurement). Concurrent calls from the camera and imports are not allowed.
- **Priority:** live camera detection takes priority over imports. Background import jobs are paused while the camera detection screen is active.
- **IO:** network, `MediaStore`, Room, and decoding run on `Dispatchers.IO` or dedicated dispatchers.

## 6. ML Pipeline and Performance

### 6.1. Pipeline

1. **Model signature check.** At the start of development, record the input/output tensor names and shapes, opset, and the single-class YOLO11 output format. The input is expected to be `1×3×640×640`; the output format is verified by a test, not assumed.
2. **Preprocessing.** Upright RGB → letterbox to `640×640` (scale by the shorter side, center, pad with `114`) → bilinear resize → `float32` `0..1` → NCHW.
3. **Inference.** ONNX Runtime for Android, CPU EP, one reused session.
4. **Postprocessing.** Confidence filter, box decoding, class-aware NMS (initial IoU 0.7), detection count limit, mapping boxes back from letterbox space to the original frame, normalization, clipping to bounds.
5. **Result.** A `Detection` list (class `turtle`, confidence, normalized box) with no dependency on ONNX Runtime.

### 6.2. Real-Time Performance

- Target: 2–5 inferences per second on a reference mid-range device while keeping recording and preview smooth.
- Rate limiting and frame skipping matter more than trying to process every frame.
- Detector load in video mode: aim for no more than ~1–1.5 CPU cores on average, measured with a profiler. The final threshold and reference devices are fixed after the baseline measurement.
- Minimize per-frame allocations: buffer reuse, a direct `ByteBuffer` for input, timely release of tensors and results, and releasing `ImageProxy` before inference starts.
- Thermal test: at least 10 minutes of recording with detection, with no significant throttling or dropped frames in the recording.

### 6.3. Optimization Plan if the Baseline Misses the Targets

1. Tune the number of ONNX Runtime threads and the analysis rate.
2. Reduce allocations and frame copies (remove intermediate bitmaps, work directly with YUV/buffers).
3. Evaluate alternative execution providers (XNNPACK, NNAPI) only if they improve performance on target devices without hurting stability.
4. A derived lightweight model: re-export YOLO11n with a 320/416 input and/or INT8 quantization. Important: the static `640×640` input cannot be reduced without a separate export.
5. Every variant is compared with the original on a set of reference images for recall/accuracy, inference time, memory, and heat. The original `best.onnx` remains the baseline for photos and offline processing.

## 7. Media and Storage

- **MediaStore:** write with `IS_PENDING` and clear the flag afterwards; delete incomplete items on failure or cancellation.
- **Folders:** `Pictures/Turtles` for full frames and original photos; `Pictures/Turtles/Crops` for crops; `Movies/Turtles` for recorded videos.
- **Formats:** photos as the original JPEG or high-quality JPEG; crops as high-quality JPEG without upscaling; video as MP4 through CameraX Recorder.
- **File names:** unique, with date/time and a short identifier to avoid collisions.
- **Safe decoding:** `inSampleSize`/target size for inference, maximum dimension checks, handling of `OutOfMemoryError` and corrupt files; region decoding where needed for crops from full-resolution images.
- **Orientation:** EXIF and `rotationDegrees` are applied once when creating the upright frame; all boxes and crops use its coordinate space.
- **Deletion:** only app-created MediaStore items; no `MANAGE_EXTERNAL_STORAGE`.

## 8. Permissions and Background Work

- `CAMERA`: requested before opening the camera; if denied, show an explanation and a retry button.
- `RECORD_AUDIO`: requested for video mode; denial does not block silent recording.
- `INTERNET`: for URL import.
- `POST_NOTIFICATIONS`: for long import progress on Android 13+; denial does not block processing.
- Foreground media processing declares the required permissions and foreground service type according to current target SDK requirements.
- No external storage read/write permissions are used.
- Background imports are queued with WorkManager; only one heavy processing job runs at a time.

## 9. Testing

### 9.1. Unit Tests (JVM)

- Preprocessing: letterbox dimensions, padding `114`, channel order, normalization.
- Postprocessing: output decoding, confidence filtering, NMS, detection limit.
- Coordinate mapping: letterbox → original frame, 90/180/270-degree rotations, portrait/landscape, crop bounds.
- Save state machine: confirmation, cooldown, re-arming, no duplicates.
- URL validation, size limits, file-name sanitization, error handling.
- ViewModel logic with fake repositories.
- `FacebookPublisherStub` and the feature flag.

### 9.2. Instrumented and Golden Tests

- Loading the model from assets and running inference on reference images. For the golden test, use an image from the source repository (with license attribution) or a proprietary set with pre-recorded results.
- Comparison tolerance against the reference: box IoU and confidence difference; initial targets are IoU ≥ 0.95 and confidence difference ≤ 0.05. Exact tolerances are fixed after the first run.
- `MediaStore` write/read tests on an emulator and a device, verifying that only app-owned files are deleted.
- Room DAO and migration tests.
- CameraX analyser instrumented tests with injected frames (no real camera required).

### 9.3. Manual Device Testing

- Camera switching is out of scope for the first version; portrait/landscape, device rotation, and multi-window are tested.
- Different Android versions between `minSdk` and `targetSdk`.
- Low-end, mid-range, and high-end devices from at least two manufacturers.
- Permission denial, low storage, corrupt files, lost URI access, import cancellation, and recording cancellation.
- H.264/HEVC codecs, variable frame rate, 4K video, long videos, and large photos.

### 9.4. Performance

- Photo and offline frame inference time, analysis FPS, CPU load, memory use, and heat over 10 minutes of recording.
- Verify there are no dropped frames or freezes in the recording while detection is active.
- Record measurement results in the documentation before release.

## 10. Work Stages

Estimates are approximate, for one developer, excluding Facebook implementation and legal review time.

| Stage | Content | Acceptance Criteria | Estimate |
| --- | --- | --- | --- |
| **0. Planning** | README and this plan | Documents are complete; decisions and open questions are recorded | done |
| **1. Project scaffold** | Gradle Kotlin DSL, version catalog, Compose, Hilt, navigation, baseline tests, lint, CI | Debug build runs; Camera, Import, and Library screens have stubs; CI is green | 0.5–1 day |
| **2. Detection core** | Add `best.onnx` with pinned source version and SHA-256; ONNX Runtime; preprocessing, postprocessing, NMS; golden tests; benchmark | Detector runs on a device/emulator; golden test passes; timing and memory measurements recorded | 2–3 days |
| **3. Storage and library** | Room, repositories, `MediaStore` writes, library and frame detail screens, deletion | Test frame and crop are saved and visible in the gallery and library; deletion affects only app files | 1–2 days |
| **4. Photo mode** | CameraX `Preview` + `ImageCapture`, permissions, capture processing, saving the original and crops, found/not found/error states | Photo in portrait and landscape is processed correctly; original and crops are saved; large photos do not cause OOM | 2–3 days |
| **5. Video mode** | `VideoCapture` + `ImageAnalysis`, overlay, save trigger, saving frames/crops, recording finalization and cancellation, measurements and optimization | Recording is not interrupted by detection; a frame and its crops are saved once per appearance; coordinates stay correct through rotation; FPS/CPU/thermal targets are met or the optimization plan is executed | 3–4 days |
| **6. Import** | Photo Picker, URI permission persistence, URL download, photo and video processing, WorkManager, progress/cancellation/errors | Gallery and URL imports work for photos and videos; invalid or oversized URLs are rejected; cancellation and failures leave no leftover files | 2–3 days |
| **7. Facebook stub** | `FramePublisher`, `FacebookPublisherStub`, feature flag, result-card action, tests | The action is visible and explains that publishing is unavailable; there is no Facebook SDK or network call; the stub is replaceable | 0.5 day |
| **8. Hardening and release** | Manual test matrix, fixes, R8/ProGuard, ABI splits, APK size, license notices, README update | All tests pass; release build is installed and verified on devices; known limitations are documented | 2–3 days |

**Total:** about 13–20 working days. Stages 2 and 3 can partly run in parallel after Stage 1; Stages 4–6 depend on the detection core and storage.

## 11. Risks and Mitigations

| Risk | Impact | Mitigation |
| --- | --- | --- |
| CPU load and heat in video mode | Dropped frames in the recording, throttling, battery drain | Asynchronous analysis with frame skipping, rate limiting, one worker, measurements, and a derived lightweight model if needed |
| CameraX does not support the required use-case combination on some devices | Recording and analysis cannot run together | Prototype verification, test matrix, clear fallback without crashing |
| Analysis-stream frames are lower resolution than the recorded video | Video snapshots are around 720p | Target the highest supported analysis resolution; if needed, add a separate step to extract a frame from the finalized MP4 |
| False positives or duplicate triggers | Excessive files | Confirmation, cooldown, and re-arming logic; tunable confidence threshold |
| OOM or slow decoding of large images | Crashes or freezes | Sampling decode, dimension checks, region decoding, error handling |
| Long videos and background execution limits | Work killed by the system | WorkManager plus foreground notification, progress, cancellation, size limits, temp-file cleanup |
| Uncertainty around model licensing | Cannot distribute the app until resolved | Review GPL-3.0 and Ultralytics terms before release; third-party notices |
| Unreliable external URLs and codecs | Import failures | Timeouts, content validation, limits, clear errors, cancellation, tests across codecs |
| CameraX/ONNX Runtime version drift | Regressions on updates | Pin versions in the version catalog; smoke tests for the detector and camera |

## 12. Open Questions and Defaults

If there are no objections to an item, the default is used.

1. **App name, `applicationId`, and UI language.** Default: English UI through string resources (other locales can be added later); `applicationId` is chosen when the Android project is initialized.
2. **`minSdk 29`.** Default: Android 10+, avoiding legacy storage permissions.
3. **App license and distribution plan.** Must be decided before the release build, since the model comes from a GPL-3.0 repository; Ultralytics terms for YOLO11 also need to be reviewed separately.
4. **Multiple turtles in one frame.** Default: save a crop for every detection above the threshold, with a per-frame limit.
5. **Photo with no turtle.** Default: do not save automatically; offer to retake or save without crops.
6. **Video snapshot quality.** Default: save the frame from the analysis stream (target 720p) immediately on detection; full-resolution extraction from the final video is a possible improvement.
7. **Facebook button.** Default: the action is visible in the result card and states that publishing is not available yet; the flag is off.
8. **Reference devices for performance targets.** At least one mid-range and one budget device need to be chosen; until then, targets are provisional.

## 13. Current State

- [x] README completed in English.
- [x] Implementation plan written in English.
- [x] Agent guidelines added in `AGENTS.md`.
- [x] Stage 1: Android project scaffold, version catalog, Compose, Hilt, navigation, CI.
- [x] Stage 2: `best.onnx` added with pinned commit and SHA-256; ONNX Runtime detector, preprocessing,
  postprocessing, NMS, golden test, and timing baseline.
- [x] Stage 3: Room entities/DAO/relations, repositories, DataStore settings, MediaStore writes/deletes,
  library list and frame details, app-owned deletion.
- [x] Stage 4: CameraX photo mode, permissions, capture processing, original + crops saving,
  found/not found/error states, temporary file handling.
- [x] Stage 5: CameraX video mode with `VideoCapture` + `ImageAnalysis`, fallback without live detection,
  overlay, pure save trigger, snapshot/crop saving, finalization and cancellation.
- [x] Stage 6: Photo Picker (and fallback), persisted URI permission, HTTPS streaming download, size/type
  validation, offline video frame sampling and best-frame-per-segment selection, WorkManager foreground
  job with progress/cancellation/cleanup.
- [x] Stage 7: `FramePublisher`, `FacebookPublisherStub`, `facebookPublishingEnabled = false`,
  disabled result-card action, tests.
- [~] Stage 8: R8 release build, ABI splits/universal APK, third-party notices, CI, emulator tests
  completed. Signing configuration, physical-device matrix, live camera verification, and 10-minute
  thermal/performance measurements remain for release.
- [ ] Facebook implementation: not started and not planned for the first version.

Implementation notes:

- Product threshold: a frame counts as containing a turtle only when at least one detection has
  confidence >= 0.80 (80%). Lower-confidence predictions are ignored for overlays, live save
  triggers, offline segment selection, photo results, and imported media.
- `DetectionDefaults`, `AppSettings`, and the feature flag live in configuration objects
  (`core/data/AppSettings.kt`); DataStore persists all tunable thresholds.
- Synchronous URL streaming uses OkHttp `execute()` in `Dispatchers.IO` with job cancellation callbacks;
  redirects are followed manually up to 5 hops and revalidated as HTTPS.
- The generated Room schema is exported to `app/schemas/`.

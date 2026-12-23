# AGENTS.md

Guidance for AI agents and contributors working in this repository.

## Project Overview

Turtles Android is a native Android app that detects turtles in photos and videos with an on-device YOLO11n model (`best.onnx`). It supports photo capture, video recording with concurrent frame analysis, media import from the gallery or a URL, an in-app result library, and a stub for future Facebook publishing.

Read [`README.md`](README.md) and [`docs/PLAN.md`](docs/PLAN.md) before starting work. They are the source of truth for scope, behaviour, and architecture. If implementation requires changing a decision from the plan, update the docs in the same change.

## Current Status

Stages 1–7 of [`docs/PLAN.md`](docs/PLAN.md) are implemented in the `:app` module, including the model file, detection core, storage/library, photo and video modes, gallery/URL import, Facebook publishing stub, unit tests, instrumented tests, CI, and release build. Stage 8 remaining work is physical-device/manual verification, signing configuration, and performance/thermal measurement; see `docs/PLAN.md` section 13 and `docs/MEASUREMENTS.md`.

## Git Worktrees

The project uses `git worktree` for parallel work:

- Do each task in its own worktree on a dedicated branch instead of switching branches in the main checkout.
- Create worktrees from up-to-date `main` (for example, `git worktree add ../turtles-android-<task> -b <type>/<short-name>`) and keep them outside the main working directory.
- Run builds, tests, and commands inside the worktree being modified, not in the main checkout.
- Do not commit directly to `main`; open changes through a branch and pull request.
- Once a branch is merged or abandoned, remove its worktree (`git worktree remove <path>`) so stale checkouts do not accumulate.
- Before deleting a worktree, make sure it has no uncommitted changes you still need.

## Language and Style

- All project artifacts must be in **English**: UI strings, code, comments, KDoc, documentation, commit messages, and PR descriptions.
- Do not add comments that merely restate the code. Keep comments focused on non-obvious reasoning, invariants, and constraints.
- Follow the language and formatting of surrounding code once the project is scaffolded.
- Commit messages use the `type: short summary` convention (for example, `docs: ...`, `feat: ...`, `fix: ...`).

## Technical Baseline

- **Platform:** native Android, Kotlin, Jetpack Compose, Material 3.
- **SDK:** `minSdk 29`; `targetSdk` and `compileSdk` track the latest stable releases when the project is initialized.
- **Architecture:** MVVM / unidirectional data flow with `StateFlow` in ViewModels; Hilt for DI; a single `:app` Gradle module organized by package.
- **Camera:** CameraX (`Preview`, `ImageCapture`, `VideoCapture`, `ImageAnalysis`).
- **Inference:** ONNX Runtime for Android, CPU execution provider, one shared session and one executor. Live camera detection has priority over background imports.
- **Model:** `best.onnx` from `IAD/tao-turtles-recognition`: YOLO11n, one class `turtle`, input `1x3x640x640` RGB NCHW in `0..1`, letterbox with padding `114`, opset 17. Do not assume the output format; verify it with a test when the model is added.
- **Data:** Room for the result index and metadata, DataStore for settings, `MediaStore` for gallery-visible files.
- **Background work:** WorkManager with a foreground notification for long imports.
- **Network:** OkHttp for URL downloads only; HTTPS only, no cleartext HTTP.
- **Images:** Coil for previews.
- **Testing:** JUnit for pure JVM logic, Compose UI tests, and instrumented tests on emulators and devices.

## Package Layout

Place new code under the planned packages:

```text
app/src/main/java/<package>/
├── core/
│   ├── detection/   # detector, preprocessing, postprocessing, NMS, Detection
│   ├── media/       # decoding, orientation, crops, MediaStore, video frames, coordinate transforms
│   ├── data/        # Room, repositories, DataStore settings
│   ├── network/     # URL download, type and size validation
│   └── publishing/  # FramePublisher, PublishResult, FacebookPublisherStub
└── feature/
    ├── camera/      # photo/video screens, ViewModels, CameraX, live detection, overlay
    ├── importer/    # gallery picker, URL input, progress/cancellation, WorkManager jobs (package `import` is a Java keyword)
    └── library/     # result list, frame details, crops, deletion, publishing stub
```

Keep pure logic (postprocessing, NMS, save trigger, coordinate transforms, URL validation) free of Android framework dependencies so it can be covered by JVM unit tests. The detection core may later move into its own Gradle module; avoid leaking feature/UI dependencies into it.

## Domain Rules and Constraints

- **On-device only:** all detection runs locally; photos and videos are never uploaded to application servers.
- **Coordinates:** bounding boxes are stored normalized (`x1, y1, x2, y2`) relative to the saved upright frame. EXIF orientation and rotation are applied once when building the upright frame; boxes and crops use that coordinate space.
- **Imported sources are never modified.** Gallery photos remain at their original URI and only crops are written to the gallery. URL photos are saved as the full result frame. For imported videos, only detected frames and crops are saved; the source video is not copied. The source picker URI permission must be persisted.
- **Deletion:** only delete files created by the app (saved frames, crops, recorded videos). Never delete imported sources or require `MANAGE_EXTERNAL_STORAGE`. Use `MediaStore` with `IS_PENDING` and clean up incomplete items on failure or cancellation.
- **Storage locations:** `Pictures/Turtles` for full frames and original photos, `Pictures/Turtles/Crops` for crops, `Movies/Turtles` for recorded videos.
- **Video mode must not interrupt recording.** Analysis uses `STRATEGY_KEEP_ONLY_LATEST`, a single worker, frame skipping, and a capped analysis rate (target 2–5 inferences per second). Saving is triggered once per turtle appearance using confirmation, cooldown, and re-arming logic in a pure, unit-tested state machine.
- **Threading:** UI on the main thread; camera analysis on a dedicated executor with `ImageProxy.close()` called promptly; inference serialized on one executor; IO on `Dispatchers.IO`. Never queue inference frames.
- **Permissions:** `CAMERA`, `RECORD_AUDIO`, `INTERNET`, `POST_NOTIFICATIONS`. Denial of `RECORD_AUDIO` must still allow silent recording. No external storage permissions.
- **Facebook publishing is a stub only.** Do not add a Facebook SDK, App ID, OAuth, tokens, Graph API calls, or Facebook-related network requests. Keep the feature flag (`facebookPublishingEnabled = false`) off. The stub must remain replaceable behind the `FramePublisher` interface.
- **Out of scope unless the task explicitly says otherwise:** species or individual identification, backend/cloud/sync, background video recording, multi-file import, manual bounding-box editing, full-resolution frame extraction from finalized MP4.

## Model and Licensing

- The model file is not in the repository yet. When adding it, pin the source repository commit, record its SHA-256 checksum, and add attribution to `THIRD_PARTY_NOTICES`.
- The model and `IAD/tao-turtles-recognition` are under GPL-3.0; Ultralytics terms for YOLO11 and trained weights also need review. Do not make license claims without checking, and flag licensing questions for human review.
- Do not commit model weights or third-party assets without recording their provenance and license.

## Testing Expectations

- Add or update unit tests for pure logic: preprocessing, postprocessing, NMS, coordinate mapping (letterbox, 90/180/270-degree rotations, portrait/landscape, crop bounds), save state machine, URL validation, ViewModel logic, and the publishing stub.
- Add instrumented/golden tests for model loading and inference against reference images with recorded tolerance (initial targets: box IoU >= 0.95, confidence delta <= 0.05).
- Test `MediaStore` writes/deletes on an emulator or device and verify only app-owned files are removed.
- Keep tests deterministic and independent of real network access or a real camera where possible.
- Run the relevant tests, lint, and build checks before finishing a change, and report what was run.

## Working Agreement for Agents

- Prefer small, focused changes that match the existing structure and naming.
- Do not add dependencies, permissions, or architectural changes without checking the plan or asking; update `docs/PLAN.md` when a decision changes.
- Keep the initial tuning values (confidence threshold, IoU, confirmations, cooldown, analysis rate, crop limit) in configuration rather than hard-coding them throughout the code.
- When a task is ambiguous or touches licensing, permissions, or user data handling, state assumptions clearly and surface the question.

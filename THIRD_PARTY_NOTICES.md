# Third-Party Notices

## Turtle detection model (`best.onnx`)

- File: `app/src/main/assets/models/best.onnx`
- Source: https://github.com/IAD/tao-turtles-recognition/blob/main/models/best.onnx
- Source repository: https://github.com/IAD/tao-turtles-recognition
- Pinned source commit: `1c01db6d399f6cf428afd8ef24650815cefa8ee5`
  (the model file was introduced in commit `c357db2f0ceef16f814ebb702ab7bddd0ab8139d`)
- SHA-256: `0a0d4c2b1c4e131f48f639b69cca577c87affbe7e08a9ec9340c05d65d2bf2ac`
- Architecture: YOLO11n, one class `turtle`, input `1x3x640x640`, opset 17
- License: GPL-3.0 (inherited from the `IAD/tao-turtles-recognition` repository)

The YOLO11 architecture and trained weights originate from Ultralytics. The Ultralytics
license terms (including AGPL-3.0 / enterprise licensing for YOLO11 and derived weights) must
be reviewed before distributing this application or the model. This notice is not legal advice.

## Reference test image (`yak-4.jpg`)

- File: `app/src/androidTest/assets/yak-4.jpg`
- Source: https://github.com/IAD/tao-turtles-recognition/blob/main/tests/fixtures/yak-4.jpg
- Pinned source commit: `c357db2f0ceef16f814ebb702ab7bddd0ab8139d`
- SHA-256: `b145af94ca57e0ede4d3b957812ffcb51b54e7bc59b389eb7dcd02c2ce60d754`
- License: GPL-3.0 (same repository)

## ONNX Runtime for Android

- Package: `com.microsoft.onnxruntime:onnxruntime-android:1.31.1`
- License: MIT

## AndroidX, Jetpack Compose, Hilt, OkHttp, Coil, Kotlin Coroutines

These dependencies are distributed under Apache-2.0 (AndroidX/Jetpack, Hilt/Dagger, OkHttp,
Coil) and Apache-2.0 (Kotlin and kotlinx.coroutines). Their license texts are included in the
corresponding artifacts.

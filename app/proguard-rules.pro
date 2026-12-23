# ONNX Runtime uses JNI and reflection; keep its classes.
-keep class ai.onnxruntime.** { *; }
-keep class com.iad.turtles.core.detection.** { *; }

# Room and Hilt generated code are covered by consumer rules.

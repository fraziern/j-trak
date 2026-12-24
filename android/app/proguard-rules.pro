# The native half of ONNX Runtime finds its Java classes, methods and fields by name.
-keep class ai.onnxruntime.** { *; }

# Readable stack traces; the class names are in build/outputs/mapping/.
-keepattributes SourceFile,LineNumberTable

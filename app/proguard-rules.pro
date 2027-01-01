# sherpa-onnx JNI callbacks: the C++ side looks classes and methods up by name.
-keep class com.k2fsa.sherpa.onnx.** { *; }

# kotlinx.serialization: keep generated serializers on the data model.
-keepattributes *Annotation*, InnerClasses, Signature
-keepclassmembers class dev.wuyx.opentts.data.** {
    *** Companion;
}
-keepclasseswithmembers class dev.wuyx.opentts.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# NanoHTTPD and OkHttp ship their own rules; nothing else to keep.

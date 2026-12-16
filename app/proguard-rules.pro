# qcom.fmradio comes from the device at runtime (<uses-library>).
-dontwarn qcom.fmradio.**
# The FM callbacks override methods of a class R8 can't see: keep their names.
-keep class com.android.wave.fm.FmTuner$Callbacks { *; }

# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses, EnclosingMethod, Signature
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class com.android.wave.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class com.android.wave.** {
    kotlinx.serialization.KSerializer serializer(...);
}

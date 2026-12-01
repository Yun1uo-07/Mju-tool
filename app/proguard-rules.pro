# 保留 kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.mju.campus.data.** {
    *** Companion;
}
-keepclasseswithmembers class com.mju.campus.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}

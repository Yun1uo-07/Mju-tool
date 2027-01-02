# ==================== kotlinx.serialization ====================
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-dontnote kotlinx.serialization.**

# 保留所有模块中 @Serializable 数据类及其生成的 Companion / $$serializer
-keepclassmembers class com.mju.campus.data.** {
    *** Companion;
}
-keepclasseswithmembers class com.mju.campus.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class com.mju.sdk.** {
    *** Companion;
}
-keepclasseswithmembers class com.mju.sdk.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class com.mju.design.** {
    *** Companion;
}
-keepclasseswithmembers class com.mju.design.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# 保留枚举值序列化反射
-keepclassmembers enum com.mju.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# ==================== WebView JS Bridge ====================
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# ==================== OkHttp / Okio / Conscrypt ====================
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# ==================== ZXing ====================
-dontwarn com.google.zxing.**

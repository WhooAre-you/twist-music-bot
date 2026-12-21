-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keep class com.twisthelper.app.data.model.** { *; }
-keepclassmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}
-keep,includedescriptorclasses class com.twisthelper.app.data.model.**$$serializer { *; }
-keepclassmembers class com.twisthelper.app.data.model.** {
    *** Companion;
}
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

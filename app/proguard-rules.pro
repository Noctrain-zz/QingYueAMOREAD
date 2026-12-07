-keepattributes SourceFile,LineNumberTable
-keepattributes *Annotation*

# Room entities, DAOs, and database
-keepclassmembers class * {
    @androidx.room.ColumnInfo <fields>;
    @androidx.room.PrimaryKey <fields>;
}
-keep class com.qingyue.reader.data.local.*Entity { *; }
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *

# WebView JS-Bridge must never be stripped or renamed by R8
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.qingyue.reader.data.remote.WebViewHtmlFetcher$FetchBridge { *; }

# Keep OkHttp / Jsoup / Kotlin Coroutines safe under R8
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.jsoup.**
-dontwarn javax.annotation.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase
-keepclassmembers class * implements okhttp3.internal.platform.Platform { *; }
-keepattributes Signature,InnerClasses,EnclosingMethod

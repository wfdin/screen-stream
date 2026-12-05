# Aturan keep untuk Ktor/CIO & coroutines bila minify diaktifkan nanti.
# Saat ini minify dinonaktifkan di buildTypes.release.
-keep class io.ktor.** { *; }
-keep class kotlinx.coroutines.** { *; }
-keep class com.example.screenstream.** { *; }
-dontwarn io.ktor.**
-dontwarn kotlinx.coroutines.**

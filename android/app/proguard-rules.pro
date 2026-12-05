# ─────────────────────────────────────────────────────────────────────────────
#  SentinelX R8 / ProGuard rules
#
#  R8 is enabled for release builds. The Gson rules below are LOAD-BEARING:
#  MasterBackup and every *Entity are serialised to JSON by field name, so if
#  R8 renames those fields, a release build silently produces backups that a
#  debug build cannot read, and cannot read its own older archives.
#  Test an export -> restore round-trip on a release build before shipping.
# ─────────────────────────────────────────────────────────────────────────────

# Keep line numbers so release crash traces stay readable, but hide file names.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# ── Gson ─────────────────────────────────────────────────────────────────────
-keepattributes Signature
-keepattributes *Annotation*
-dontwarn sun.misc.**

# Gson uses generic type tokens reflectively
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken

# The backup container and every entity it holds are serialised by field name.
-keep class com.nikhil.sentinelx.viewmodel.MasterBackup { *; }
-keep class com.nikhil.sentinelx.data.** { *; }

# Preserve field names on anything Gson touches
-keepclassmembers class com.nikhil.sentinelx.viewmodel.MasterBackup {
    <fields>;
}
-keepclassmembers class com.nikhil.sentinelx.data.** {
    <fields>;
}

# Kotlin data classes: keep synthesised metadata Gson/Kotlin reflection needs
-keep class kotlin.Metadata { *; }

# ── Room ─────────────────────────────────────────────────────────────────────
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-dontwarn androidx.room.paging.**

# ── SQLCipher ────────────────────────────────────────────────────────────────
# JNI bridge — these are resolved by name from native code.
-keep class net.zetetic.database.** { *; }
-keep class net.sqlcipher.** { *; }
-dontwarn net.zetetic.**
-dontwarn net.sqlcipher.**

# ── ML Kit (on-device text recognition) ──────────────────────────────────────
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**

# ── UCrop ────────────────────────────────────────────────────────────────────
-dontwarn com.yalantis.ucrop**
-keep class com.yalantis.ucrop** { *; }
-keep interface com.yalantis.ucrop** { *; }

# ── Lottie ───────────────────────────────────────────────────────────────────
-dontwarn com.airbnb.lottie.**
-keep class com.airbnb.lottie.** { *; }

# ── Sentinel Cloud ────────────────────────────────────────────────────────────
# The sync envelope ({k, v, d, a}), the API payloads and the stored account are all
# Gson-serialised by field name. Renaming them would break the wire format between
# devices (and the account file across app updates).
-keep class com.nikhil.sentinelx.cloud.** { *; }
-keepclassmembers class com.nikhil.sentinelx.cloud.** { <fields>; }
-dontwarn org.bouncycastle.**

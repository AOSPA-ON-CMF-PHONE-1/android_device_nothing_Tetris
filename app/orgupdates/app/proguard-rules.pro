# Copyright (C) 2026 Paranoid Android
# SPDX-License-Identifier: Apache-2.0

-keepattributes SourceFile,LineNumberTable
-keep class com.anshuman.aospa.orgupdate.network.** { *; }
-keep class com.anshuman.aospa.orgupdate.data.local.** { *; }
-keep class * extends androidx.room.RoomDatabase
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-dontwarn kotlinx.serialization.**
-dontwarn okhttp3.**
-dontwarn okio.**

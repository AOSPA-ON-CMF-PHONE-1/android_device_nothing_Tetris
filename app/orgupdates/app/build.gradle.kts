/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

fun propOrEnv(name: String, default: String = ""): String =
    (project.findProperty(name) as? String)?.takeIf { it.isNotBlank() }
        ?: System.getenv(name)?.takeIf { it.isNotBlank() }
        ?: default

android {
    namespace = "com.anshuman.aospa.orgupdate"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.anshuman.aospa.orgupdate"
        minSdk = 34
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"

        // Optional Gradle build-time overrides mirroring AOSPA device-tree variables.
        // Owner variables remain strictly independent from device maintainer variables.
        propOrEnv("DOLBY_GITHUB_ORG").takeIf { it.isNotBlank() }?.let {
            resValue("string", "dolby_github_org", it)
        }
        propOrEnv("DOLBY_OWNER_NAME").takeIf { it.isNotBlank() }?.let {
            resValue("string", "dolby_owner_name", it)
        }
        propOrEnv("DOLBY_OWNER_GITHUB").takeIf { it.isNotBlank() }?.let {
            resValue("string", "dolby_owner_github", it)
        }
        propOrEnv("DOLBY_DEVICE_MAINTAINER").takeIf { it.isNotBlank() }?.let {
            resValue("string", "dolby_device_maintainer", it)
        }
        propOrEnv("DOLBY_DEVICE_NAME").takeIf { it.isNotBlank() }?.let {
            resValue("string", "dolby_device_name", it)
        }
    }

    sourceSets {
        getByName("main") {
            kotlin.srcDirs(
                "src/main/kotlin",
                "../core/src/main/kotlin",
                "../device-config/src/main/kotlin",
                "../domain/src/main/kotlin",
                "../network/src/main/kotlin",
                "../data/src/main/kotlin",
                "../repository/src/main/kotlin",
                "../ui/src/main/kotlin",
            )
        }
        getByName("test") {
            kotlin.srcDirs("../domain/src/test/kotlin")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.foundation:foundation:1.8.0")
    implementation("androidx.compose.animation:animation:1.8.0")
    implementation("androidx.compose.material3:material3:1.5.0-alpha16")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.navigation:navigation-compose:2.8.9")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("androidx.datastore:datastore-preferences:1.1.4")
    implementation("androidx.room:room-runtime:2.7.1")
    implementation("androidx.room:room-ktx:2.7.1")
    ksp("androidx.room:room-compiler:2.7.1")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.0")

    testImplementation("junit:junit:4.13.2")
}

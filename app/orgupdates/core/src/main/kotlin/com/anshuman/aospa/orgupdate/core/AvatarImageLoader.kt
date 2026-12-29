/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.anshuman.aospa.orgupdate.core

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap

/**
 * Memory-bounded avatar & organization logo loader backed by OkHttp's disk cache
 * and an in-memory [LruCache], with in-flight request deduplication.
 */
class AvatarImageLoader(
    private val httpClient: OkHttpClient,
    maxMemoryKb: Int = 16 * 1024,
) {
    private val memoryCache = object : LruCache<String, Bitmap>(maxMemoryKb) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<Bitmap?>>()

    fun getCached(url: String?): Bitmap? {
        if (url.isNullOrBlank()) return null
        return memoryCache.get(url)
    }

    suspend fun load(url: String?, targetSizePx: Int = 160): Bitmap? {
        if (url.isNullOrBlank()) return null
        memoryCache.get(url)?.let { return it }

        val existing = inFlight[url]
        if (existing != null) return existing.await()

        val deferred = CompletableDeferred<Bitmap?>()
        val raced = inFlight.putIfAbsent(url, deferred)
        if (raced != null) return raced.await()

        return try {
            val bitmap = withContext(Dispatchers.IO) {
                fetchAndDecode(url, targetSizePx)
            }
            if (bitmap != null) {
                memoryCache.put(url, bitmap)
            }
            deferred.complete(bitmap)
            bitmap
        } catch (_: Exception) {
            deferred.complete(null)
            null
        } finally {
            inFlight.remove(url)
        }
    }

    private fun fetchAndDecode(url: String, targetSizePx: Int): Bitmap? {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "image/*")
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val bytes = response.body?.bytes() ?: return null
            if (bytes.isEmpty()) return null

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, targetSizePx)
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
        }
    }

    private fun calculateInSampleSize(width: Int, height: Int, reqSize: Int): Int {
        var sample = 1
        if (width > reqSize || height > reqSize) {
            val halfW = width / 2
            val halfH = height / 2
            while ((halfW / sample) >= reqSize && (halfH / sample) >= reqSize) {
                sample *= 2
            }
        }
        return sample.coerceAtLeast(1)
    }
}

/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.aospa.settings.tetris.tools

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

enum class SpeedTestTransport(val label: String, val capability: Int) {
    WIFI("Wi-Fi", NetworkCapabilities.TRANSPORT_WIFI),
    MOBILE("Mobile Data", NetworkCapabilities.TRANSPORT_CELLULAR),
}

data class SpeedTestResult(
    val transport: SpeedTestTransport,
    val success: Boolean,
    val latencyMs: Long = 0L,
    val downloadMbps: Double = 0.0,
    val uploadMbps: Double = 0.0,
    val error: String? = null,
)

/**
 * Separate Wi-Fi and Mobile speed test binding explicitly to the matching active [Network]
 * transport so Wi-Fi and Cellular links are tested independently.
 */
object SpeedTestEngine {

    private const val PING_URL = "https://speed.cloudflare.com/cdn-cgi/trace"
    private const val DOWNLOAD_URL = "https://speed.cloudflare.com/__down?bytes=4000000"
    private const val UPLOAD_URL = "https://speed.cloudflare.com/__up"

    suspend fun runTest(
        context: Context,
        transport: SpeedTestTransport,
        onStatus: (String) -> Unit,
    ): SpeedTestResult = withContext(Dispatchers.IO) {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val network = findTransportNetwork(cm, transport.capability)
            ?: return@withContext SpeedTestResult(
                transport = transport,
                success = false,
                error = "${transport.label} is not currently connected.",
            )

        try {
            onStatus("Measuring ${transport.label} latency...")
            val latencyMs = measureLatency(network)

            onStatus("Testing ${transport.label} download (4 MB)...")
            val downMbps = measureDownload(network)

            onStatus("Testing ${transport.label} upload (1 MB)...")
            val upMbps = measureUpload(network)

            SpeedTestResult(
                transport = transport,
                success = true,
                latencyMs = latencyMs,
                downloadMbps = downMbps,
                uploadMbps = upMbps,
            )
        } catch (e: Exception) {
            SpeedTestResult(
                transport = transport,
                success = false,
                error = e.message ?: "Network test failed on ${transport.label}",
            )
        }
    }

    private fun findTransportNetwork(cm: ConnectivityManager, transportCap: Int): Network? {
        val active = cm.activeNetwork
        if (active != null) {
            val caps = cm.getNetworkCapabilities(active)
            if (caps != null && caps.hasTransport(transportCap) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            ) {
                return active
            }
        }
        @Suppress("DEPRECATION")
        return cm.allNetworks.firstOrNull { net ->
            val caps = cm.getNetworkCapabilities(net)
            caps != null && caps.hasTransport(transportCap) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
    }

    private fun measureLatency(network: Network): Long {
        val start = System.nanoTime()
        val conn = (network.openConnection(URL(PING_URL)) as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            useCaches = false
            requestMethod = "GET"
        }
        try {
            conn.inputStream.use { it.readBytes() }
            return ((System.nanoTime() - start) / 1_000_000L).coerceAtLeast(1L)
        } finally {
            conn.disconnect()
        }
    }

    private fun measureDownload(network: Network): Double {
        val start = System.nanoTime()
        val conn = (network.openConnection(URL(DOWNLOAD_URL)) as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            useCaches = false
        }
        var totalBytes = 0L
        try {
            val buf = ByteArray(16_384)
            conn.inputStream.use { stream ->
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    totalBytes += read
                }
            }
        } finally {
            conn.disconnect()
        }
        val elapsedSec = ((System.nanoTime() - start) / 1_000_000_000.0).coerceAtLeast(0.05)
        return (totalBytes * 8.0) / (elapsedSec * 1_000_000.0)
    }

    private fun measureUpload(network: Network): Double {
        val payload = ByteArray(1_000_000) { 0x5A }
        val start = System.nanoTime()
        val conn = (network.openConnection(URL(UPLOAD_URL)) as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            useCaches = false
            doOutput = true
            requestMethod = "POST"
            setFixedLengthStreamingMode(payload.size)
            setRequestProperty("Content-Type", "application/octet-stream")
        }
        try {
            conn.outputStream.use { it.write(payload) }
            runCatching { conn.inputStream.use { it.readBytes() } }
        } finally {
            conn.disconnect()
        }
        val elapsedSec = ((System.nanoTime() - start) / 1_000_000_000.0).coerceAtLeast(0.05)
        return (payload.size * 8.0) / (elapsedSec * 1_000_000.0)
    }
}

package com.example.offlinespeech

import android.content.Context
import android.util.Log
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

class ModelDownloader(private val context: Context) {

    data class Progress(
        val fileLabel: String,
        val fileIndex: Int,
        val fileCount: Int,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val overallFraction: Float,
    )

    fun interface ProgressListener {
        fun onProgress(progress: Progress)
    }

    fun ensureModels(includeDpdfNet: Boolean, listener: ProgressListener) {
        val dir = ModelStore.modelsDir(context)
        if (!dir.exists() && !dir.mkdirs()) {
            throw IllegalStateException("Cannot create ${dir.absolutePath}")
        }

        val jobs = mutableListOf(
            Job(
                label = "ASR",
                dest = ModelStore.asrFile(context),
                gzip = true,
                minBytes = ModelStore.MIN_ASR_BYTES,
                urls = listOf(
                    "https://raw.githubusercontent.com/dkaraush/tinyasr/main/models/en-ru-uk.tzf.gz",
                    "https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/en-ru-uk.tzf.gz",
                ),
                expectedDownloadBytes = 33_400_935L,
            ),
            Job(
                label = "VAD",
                dest = ModelStore.vadFile(context),
                gzip = true,
                minBytes = ModelStore.MIN_VAD_BYTES,
                urls = listOf(
                    "https://raw.githubusercontent.com/dkaraush/tinyasr/main/models/silero_vad.onnx.gz",
                    "https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/silero_vad.onnx.gz",
                ),
                expectedDownloadBytes = 1_936_861L,
            ),
        )
        if (includeDpdfNet) {
            jobs += Job(
                label = "DPDFNet",
                dest = ModelStore.dpdfNetFile(context),
                gzip = false,
                minBytes = ModelStore.MIN_DPDFNET_BYTES,
                urls = listOf(
                    "https://huggingface.co/Ceva-IP/DPDFNet/resolve/main/onnx/baseline.onnx",
                    "https://github.com/k2-fsa/sherpa-onnx/releases/download/speech-enhancement-models/dpdfnet_baseline.onnx",
                ),
                expectedDownloadBytes = 8_722_707L,
            )
        }

        val totalExpected = jobs.sumOf { it.expectedDownloadBytes }.coerceAtLeast(1L)
        var completedExpected = 0L
        jobs.forEachIndexed { index, job ->
            if (job.dest.isFile && job.dest.length() >= job.minBytes) {
                completedExpected += job.expectedDownloadBytes
                listener.onProgress(
                    Progress(
                        fileLabel = job.label,
                        fileIndex = index + 1,
                        fileCount = jobs.size,
                        downloadedBytes = job.expectedDownloadBytes,
                        totalBytes = job.expectedDownloadBytes,
                        overallFraction = completedExpected.toFloat() / totalExpected.toFloat(),
                    ),
                )
                return@forEachIndexed
            }
            downloadJob(job, index, jobs.size, completedExpected, totalExpected, listener)
            completedExpected += job.expectedDownloadBytes
        }
    }

    private fun downloadJob(
        job: Job,
        index: Int,
        count: Int,
        completedExpected: Long,
        totalExpected: Long,
        listener: ProgressListener,
    ) {
        var lastError: Exception? = null
        for (url in job.urls) {
            try {
                downloadFrom(url, job, index, count, completedExpected, totalExpected, listener)
                if (job.dest.isFile && job.dest.length() >= job.minBytes) {
                    return
                }
                throw IllegalStateException("${job.label} is incomplete after download")
            } catch (e: Exception) {
                lastError = e
                Log.w(TAG, "Download failed for ${job.label} from $url", e)
                File(job.dest.parentFile, job.dest.name + ".part").delete()
                File(job.dest.parentFile, job.dest.name + ".gz.part").delete()
                if (e is InterruptedException || Thread.currentThread().isInterrupted) {
                    throw e
                }
            }
        }
        throw lastError ?: IllegalStateException("Unable to download ${job.label}")
    }

    private fun downloadFrom(
        url: String,
        job: Job,
        index: Int,
        count: Int,
        completedExpected: Long,
        totalExpected: Long,
        listener: ProgressListener,
    ) {
        val downloadTmp = File(job.dest.parentFile, job.dest.name + if (job.gzip) ".gz.part" else ".part")
        val outputTmp = File(job.dest.parentFile, job.dest.name + ".part")
        downloadTmp.delete()
        outputTmp.delete()

        val connection = open(url)
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code for $url")
            }
            val total = connection.contentLengthLong.takeIf { it > 0 } ?: job.expectedDownloadBytes
            BufferedInputStream(connection.inputStream).use { input ->
                FileOutputStream(downloadTmp).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var downloaded = 0L
                    while (true) {
                        if (Thread.currentThread().isInterrupted) {
                            throw InterruptedException("Download interrupted")
                        }
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val fileFraction = if (total > 0) downloaded.toFloat() / total.toFloat() else 0f
                        val overall = (completedExpected + fileFraction * job.expectedDownloadBytes) / totalExpected.toFloat()
                        listener.onProgress(
                            Progress(
                                fileLabel = job.label,
                                fileIndex = index + 1,
                                fileCount = count,
                                downloadedBytes = downloaded,
                                totalBytes = total,
                                overallFraction = overall.coerceIn(0f, 1f),
                            ),
                        )
                    }
                    output.flush()
                }
            }
        } finally {
            connection.disconnect()
        }

        if (job.gzip) {
            gunzip(downloadTmp, outputTmp)
            downloadTmp.delete()
        } else {
            if (!downloadTmp.renameTo(outputTmp)) {
                downloadTmp.copyTo(outputTmp, overwrite = true)
                downloadTmp.delete()
            }
        }

        if (outputTmp.length() < job.minBytes) {
            outputTmp.delete()
            throw IllegalStateException("${job.label} failed integrity check")
        }
        if (job.dest.exists()) {
            job.dest.delete()
        }
        if (!outputTmp.renameTo(job.dest)) {
            outputTmp.copyTo(job.dest, overwrite = true)
            outputTmp.delete()
        }
    }

    private fun gunzip(source: File, dest: File) {
        GZIPInputStream(BufferedInputStream(source.inputStream())).use { input ->
            FileOutputStream(dest).use { output ->
                input.copyTo(output, 64 * 1024)
                output.flush()
            }
        }
    }

    private fun open(url: String): HttpURLConnection {
        var current = url
        repeat(8) {
            val connection = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", "VoiceHelperForYm/1.0")
                setRequestProperty("Accept", "*/*")
            }
            val code = connection.responseCode
            if (code in 300..399) {
                val next = connection.getHeaderField("Location")
                connection.disconnect()
                if (next.isNullOrBlank()) {
                    throw IllegalStateException("Redirect without Location from $current")
                }
                current = if (next.startsWith("http")) next else URL(URL(current), next).toString()
            } else {
                return connection
            }
        }
        throw IllegalStateException("Too many redirects for $url")
    }

    private data class Job(
        val label: String,
        val dest: File,
        val gzip: Boolean,
        val minBytes: Long,
        val urls: List<String>,
        val expectedDownloadBytes: Long,
    )

    companion object {
        private const val TAG = "ModelDownloader"
    }
}

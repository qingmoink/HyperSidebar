package com.qingmoink.hypersidebar.ui

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.provider.OpenableColumns
import com.qingmoink.hypersidebar.ThemePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal data class VideoTrimInfo(
    val durationMs: Long,
    val fileSizeBytes: Long,
    val displayWidth: Int,
    val displayHeight: Int,
    val rotationDegrees: Int,
    val hasAudioTrack: Boolean,
    val videoTrackBytes: Long,
    val bucketDurationUs: Long,
    val cumulativeVideoBytes: LongArray,
    val syncTimesUs: LongArray
) {
    /**
     * Estimates the output file size in bytes when trimming `[startMs, endMs]`
     * losslessly (video track only, starting from nearest sync frame <= startMs).
     */
    fun estimateTrimmedBytes(startMs: Long, endMs: Long): Long {
        if (durationMs <= 0L || endMs <= startMs) return 0L
        val clampedStartUs = (startMs.coerceIn(0L, durationMs)) * 1000L
        val clampedEndUs = (endMs.coerceIn(startMs, durationMs)) * 1000L

        if (cumulativeVideoBytes.size > 1 && bucketDurationUs > 0L && videoTrackBytes > 0L) {
            val actualStartUs = findPreviousSyncUs(clampedStartUs)
            val startBucket = (actualStartUs / bucketDurationUs)
                .toInt()
                .coerceIn(0, cumulativeVideoBytes.lastIndex)
            val endBucket = ((clampedEndUs + bucketDurationUs - 1L) / bucketDurationUs)
                .toInt()
                .coerceIn(startBucket, cumulativeVideoBytes.lastIndex)
            val rawVideoBytes = (cumulativeVideoBytes[endBucket] - cumulativeVideoBytes[startBucket])
                .coerceAtLeast(0L)
            // Account for MP4 moov/stbl container overhead (~0.8% + 48 KB)
            val overhead = 48L * 1024L + (rawVideoBytes / 125L)
            return rawVideoBytes + overhead
        }

        val fraction = ((endMs - startMs).toDouble() / durationMs.toDouble()).coerceIn(0.0, 1.0)
        val estimated = (fileSizeBytes * fraction).toLong()
        return estimated.coerceAtLeast(64L * 1024L)
    }

    /**
     * Picks a convenient default end timestamp (starting from 0 ms) that fits
     * comfortably under [maxBytes] with a small safety margin for keyframe/muxer overhead.
     */
    fun suggestedInitialEndMs(maxBytes: Long = ThemePrefs.MAX_VIDEO_BYTES): Long {
        if (durationMs <= 1000L) return durationMs
        val targetBytes = (maxBytes * 0.85).toLong()
        if (estimateTrimmedBytes(0L, durationMs) <= maxBytes) {
            return durationMs
        }
        var low = 1000L
        var high = durationMs
        var best = low
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (estimateTrimmedBytes(0L, mid) <= targetBytes) {
                best = mid
                low = mid + 100L
            } else {
                high = mid - 100L
            }
        }
        return best.coerceIn(min(1000L, durationMs), durationMs)
    }

    private fun findPreviousSyncUs(targetUs: Long): Long {
        if (syncTimesUs.isEmpty()) return targetUs
        var lo = 0
        var hi = syncTimesUs.lastIndex
        var ans = 0
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (syncTimesUs[mid] <= targetUs) {
                ans = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return syncTimesUs[ans].coerceAtMost(targetUs)
    }
}

internal object VideoTrimHelper {
    private const val BUCKET_COUNT = 1000

    fun queryUriFileSize(context: Context, uri: Uri): Long {
        if (uri.scheme == "file" && uri.path != null) {
            val f = File(uri.path!!)
            if (f.isFile) return f.length()
        }
        val afdSize = runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
        }.getOrNull() ?: -1L
        if (afdSize > 0L) return afdSize
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !cursor.isNull(idx)) cursor.getLong(idx) else -1L
                } else {
                    -1L
                }
            }
        }.getOrNull() ?: -1L
    }

    fun formatSizeMb(bytes: Long): String {
        val mb = bytes.coerceAtLeast(0L) / (1024.0 * 1024.0)
        return String.format(java.util.Locale.US, "%.1f MB", mb)
    }

    fun formatTimeMs(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val totalSeconds = clamped / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        val tenths = (clamped % 1000L) / 100L
        return if (minutes >= 60L) {
            val hours = minutes / 60L
            val remMin = minutes % 60L
            String.format(java.util.Locale.US, "%d:%02d:%02d", hours, remMin, seconds)
        } else {
            String.format(java.util.Locale.US, "%02d:%02d.%d", minutes, seconds, tenths)
        }
    }

    suspend fun inspectVideo(context: Context, uri: Uri): VideoTrimInfo = withContext(Dispatchers.IO) {
        val fileSize = queryUriFileSize(context, uri)
        val retriever = MediaMetadataRetriever()
        val durationMs: Long
        val rawW: Int
        val rawH: Int
        val rotation: Int
        try {
            retriever.setDataSource(context, uri)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.coerceAtLeast(0L) ?: 0L
            rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
        } finally {
            runCatching { retriever.release() }
        }

        if (durationMs <= 0L) {
            error(localized(context, "无法读取视频时长", "Could not read video duration"))
        }

        val swapped = rotation == 90 || rotation == 270
        val displayW = if (swapped) rawH else rawW
        val displayH = if (swapped) rawW else rawH

        var hasAudio = false
        var totalVideoBytes = 0L
        val durationUs = durationMs * 1000L
        val bucketDurationUs = max(1L, (durationUs + BUCKET_COUNT - 1L) / BUCKET_COUNT)
        val bucketSizes = LongArray(BUCKET_COUNT + 1)
        val syncList = ArrayList<Long>(256)

        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            var videoTrackIndex = -1
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") && videoTrackIndex < 0) {
                    videoTrackIndex = i
                } else if (mime.startsWith("audio/")) {
                    hasAudio = true
                }
            }
            if (videoTrackIndex >= 0) {
                extractor.selectTrack(videoTrackIndex)
                var samplesScanned = 0
                while (true) {
                    if (samplesScanned and 0x3FF == 0) {
                        currentCoroutineContext().ensureActive()
                    }
                    val sampleTime = extractor.sampleTime
                    if (sampleTime < 0L) break
                    val size = extractor.sampleSize
                    if (size > 0L) {
                        val bucket = (sampleTime / bucketDurationUs).toInt().coerceIn(0, BUCKET_COUNT - 1)
                        bucketSizes[bucket + 1] += size
                        totalVideoBytes += size
                    }
                    if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                        syncList.add(sampleTime)
                    }
                    samplesScanned++
                    if (!extractor.advance()) break
                }
            }
        } catch (_: Throwable) {
            totalVideoBytes = 0L
        } finally {
            runCatching { extractor.release() }
        }

        val cumulative = if (totalVideoBytes > 0L) {
            LongArray(BUCKET_COUNT + 1).also { acc ->
                var running = 0L
                for (i in 1..BUCKET_COUNT) {
                    running += bucketSizes[i]
                    acc[i] = running
                }
            }
        } else {
            LongArray(0)
        }

        syncList.sort()
        VideoTrimInfo(
            durationMs = durationMs,
            fileSizeBytes = fileSize,
            displayWidth = displayW.coerceAtLeast(1),
            displayHeight = displayH.coerceAtLeast(1),
            rotationDegrees = rotation,
            hasAudioTrack = hasAudio,
            videoTrackBytes = totalVideoBytes,
            bucketDurationUs = bucketDurationUs,
            cumulativeVideoBytes = cumulative,
            syncTimesUs = syncList.toLongArray()
        )
    }

    suspend fun extractFilmstrip(
        context: Context,
        uri: Uri,
        durationMs: Long,
        count: Int = 8
    ): List<Bitmap> = withContext(Dispatchers.IO) {
        if (durationMs <= 0L || count <= 0) return@withContext emptyList()
        val retriever = MediaMetadataRetriever()
        val frames = ArrayList<Bitmap>(count)
        try {
            retriever.setDataSource(context, uri)
            val stepUs = (durationMs * 1000L) / count
            for (i in 0 until count) {
                currentCoroutineContext().ensureActive()
                val timeUs = (i * stepUs + stepUs / 2L).coerceIn(0L, durationMs * 1000L)
                val raw = runCatching {
                    retriever.getScaledFrameAtTime(
                        timeUs,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        180,
                        180
                    )
                }.getOrNull() ?: runCatching {
                    retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }.getOrNull()
                if (raw != null) {
                    val maxDim = max(raw.width, raw.height)
                    val scaled = if (maxDim > 180) {
                        val ratio = 180f / maxDim
                        Bitmap.createScaledBitmap(
                            raw,
                            (raw.width * ratio).roundToInt().coerceAtLeast(1),
                            (raw.height * ratio).roundToInt().coerceAtLeast(1),
                            true
                        ).also { if (it !== raw) raw.recycle() }
                    } else {
                        raw
                    }
                    frames.add(scaled)
                }
            }
        } catch (_: Throwable) {
            // Return whatever thumbnails were successfully extracted.
        } finally {
            runCatching { retriever.release() }
        }
        frames
    }

    /**
     * Losslessly trims the video track of [uri] between `[startMs, endMs]` using
     * MediaExtractor + MediaMuxer (audio stripped since sidebar videos are muted).
     */
    suspend fun trimVideoToCache(
        context: Context,
        uri: Uri,
        kind: BackgroundKind,
        startMs: Long,
        endMs: Long,
        rotationDegrees: Int
    ): File = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var outputFile: File? = null
        try {
            extractor.setDataSource(context, uri, null)
            var videoTrackIndex = -1
            var videoFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/")) {
                    videoTrackIndex = i
                    videoFormat = format
                    break
                }
            }
            if (videoTrackIndex < 0 || videoFormat == null) {
                error(localized(context, "未找到视频轨道", "No video track found"))
            }

            val mime = videoFormat.getString(MediaFormat.KEY_MIME) ?: "video/avc"
            val isWebm = mime.contains("vp8", ignoreCase = true) ||
                mime.contains("vp9", ignoreCase = true)
            val ext = if (isWebm) ".webm" else ".mp4"
            val formatCode = if (isWebm) {
                MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
            } else {
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            }
            val outFile = File.createTempFile(
                "trimmed_${kind.name.lowercase()}_",
                ext,
                context.cacheDir
            )
            outputFile = outFile

            val maxInput = if (videoFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                videoFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
            } else {
                2 * 1024 * 1024
            }
            val bufferSize = maxInput.coerceIn(1024 * 1024, 8 * 1024 * 1024)
            val buffer = ByteBuffer.allocate(bufferSize)
            val bufferInfo = MediaCodec.BufferInfo()

            extractor.selectTrack(videoTrackIndex)
            val startUs = startMs.coerceAtLeast(0L) * 1000L
            val endUs = endMs.coerceAtLeast(startMs + 100L) * 1000L
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val trackRotation = if (videoFormat.containsKey(MediaFormat.KEY_ROTATION)) {
                videoFormat.getInteger(MediaFormat.KEY_ROTATION)
            } else {
                rotationDegrees
            }

            muxer = MediaMuxer(outFile.absolutePath, formatCode)
            if (trackRotation in setOf(0, 90, 180, 270)) {
                muxer.setOrientationHint(trackRotation)
            }
            val muxerTrack = muxer.addTrack(videoFormat)
            muxer.start()
            muxerStarted = true

            var baseTimeUs = -1L
            var writtenFrames = 0
            while (true) {
                if (writtenFrames and 0x3F == 0) {
                    currentCoroutineContext().ensureActive()
                }
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break
                val sampleTimeUs = extractor.sampleTime
                if (sampleTimeUs < 0L) break
                if (sampleTimeUs > endUs && writtenFrames > 0) break

                if (baseTimeUs < 0L) {
                    baseTimeUs = sampleTimeUs
                }
                val relativePtsUs = (sampleTimeUs - baseTimeUs).coerceAtLeast(0L)
                bufferInfo.offset = 0
                bufferInfo.size = sampleSize
                bufferInfo.presentationTimeUs = relativePtsUs
                val extractorFlags = extractor.sampleFlags
                var codecFlags = 0
                if ((extractorFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
                }
                if ((extractorFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
                    codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
                }
                bufferInfo.flags = codecFlags
                muxer.writeSampleData(muxerTrack, buffer, bufferInfo)
                writtenFrames++
                if (!extractor.advance()) break
            }

            if (writtenFrames == 0) {
                error(localized(context, "所选区间内没有可导出的视频帧", "No video frames found in selected range"))
            }
            muxer.stop()
            muxerStarted = false
            muxer.release()
            muxer = null

            if (!outFile.isFile || outFile.length() <= 0L) {
                error(localized(context, "视频裁剪导出失败", "Failed to export trimmed video"))
            }
            outFile
        } catch (t: Throwable) {
            runCatching { if (muxerStarted) muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { outputFile?.delete() }
            throw t
        } finally {
            runCatching { extractor.release() }
        }
    }
}

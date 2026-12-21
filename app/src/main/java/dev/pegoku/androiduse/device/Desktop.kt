package dev.pegoku.androiduse.device

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import dev.pegoku.androiduse.shell.ShizukuShell
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Consume frames continuously so SurfaceFlinger never stalls while the model is thinking. */
internal class Desktop {
    private val reader = ImageReader.newInstance(WIDTH, HEIGHT, PixelFormat.RGBA_8888, 3)
    private val thread = HandlerThread("desktop-frames").apply { start() }
    private var frame: Image? = null
    private var closed = false

    suspend fun open(allowLocked: Boolean): Int {
        reader.setOnImageAvailableListener({ source ->
            synchronized(this) {
                if (!closed) source.acquireLatestImage()?.let {
                    frame?.close()
                    frame = it
                }
            }
        }, Handler(thread.looper))
        return ShizukuShell.call { createDesktop(reader.surface, WIDTH, HEIGHT, 320, allowLocked) }
            .also { check(it > 0) { "Invalid virtual display ID" } }
    }

    @Synchronized
    fun screenshot(): Bitmap {
        check(!closed)
        // Android may render nothing until the first activity is launched.
        val image = frame ?: return Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val plane = image.planes.single()
        check(plane.pixelStride == 4)
        val pixels = plane.buffer.duplicate()
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        if (plane.rowStride == WIDTH * 4) {
            bitmap.copyPixelsFromBuffer(pixels)
        } else {
            val packed = java.nio.ByteBuffer.allocate(WIDTH * HEIGHT * 4)
            repeat(HEIGHT) { y ->
                val start = y * plane.rowStride
                pixels.limit(start + WIDTH * 4).position(start)
                packed.put(pixels)
            }
            packed.flip()
            bitmap.copyPixelsFromBuffer(packed)
        }
        return bitmap
    }

    suspend fun close() = withContext(NonCancellable) {
        try {
            ShizukuShell.call { releaseDesktop() }
        } finally {
            synchronized(this@Desktop) {
                closed = true
                frame?.close()
                frame = null
                reader.close()
            }
            thread.quitSafely()
        }
    }

    companion object {
        const val WIDTH = 720
        const val HEIGHT = 1280
    }
}

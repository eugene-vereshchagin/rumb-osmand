package net.osmand.plus.rumb

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import osmand.model.store.ImageCodec
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Сжатие фото к точке на Android (BitmapFactory), то же, что на ПК делает AWT: поворот по EXIF,
 * длинная сторона до maxSide, прозрачное — на белом, JPEG.
 */
object AndroidImageCodec : ImageCodec {
	override fun toJpeg(bytes: ByteArray, orientation: Int, maxSide: Int, quality: Float): ByteArray? {
		val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
		BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
		if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
		// Снимок телефона 4000×3000 целиком в память не берём: сначала грубо, степенью двойки
		var sample = 1
		while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
		val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
			BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null

		val deg = when (orientation) { 3 -> 180f; 6 -> 90f; 8 -> 270f; else -> 0f }
		val k = minOf(1f, maxSide.toFloat() / max(src.width, src.height))
		val sw = max(1, (src.width * k).roundToInt()); val sh = max(1, (src.height * k).roundToInt())
		val (w, h) = if (deg == 90f || deg == 270f) sh to sw else sw to sh
		val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
		Canvas(out).apply {
			drawColor(Color.WHITE)
			val m = Matrix().apply {
				postScale(sw.toFloat() / src.width, sh.toFloat() / src.height)
				postTranslate(-sw / 2f, -sh / 2f)
				postRotate(deg)
				postTranslate(w / 2f, h / 2f)
			}
			drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG))
		}
		src.recycle()
		val buf = ByteArrayOutputStream()
		out.compress(Bitmap.CompressFormat.JPEG, (quality * 100).roundToInt(), buf)
		out.recycle()
		return buf.toByteArray()
	}
}

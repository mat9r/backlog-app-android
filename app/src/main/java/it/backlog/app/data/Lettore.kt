package it.backlog.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import it.backlog.core.RigaFoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Legge il testo di una foto direttamente sul telefono: l'immagine non viene mandata da nessuna parte. */
object Lettore {
    /** I dorsi in verticale si leggono già così. [girata]: se non si legge quasi niente, prova a girare la foto. -> una lista di righe per ogni verso */
    suspend fun leggi(ctx: Context, uri: Uri, girata: Boolean = false): List<List<RigaFoto>> {
        val bmp = withContext(Dispatchers.IO) { carica(ctx, uri, 2600) }
        val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val out = ArrayList<List<RigaFoto>>()
            for (rot in if (girata) listOf(0, 90, 270) else listOf(0)) {
                if ((out.firstOrNull()?.size ?: 0) >= 3) break
                val t = suspendCancellableCoroutine { c ->
                    client.process(InputImage.fromBitmap(bmp, rot)).addOnSuccessListener { r -> if (c.isActive) c.resume(r) }.addOnFailureListener { e -> if (c.isActive) c.resumeWithException(e) }
                }
                out += t.textBlocks.flatMap { b -> b.lines }.map { l ->
                    val box = l.boundingBox
                    RigaFoto(l.text, if (box == null) 1f else minOf(box.height(), box.width()).toFloat())
                }
            }
            return out
        } finally { client.close() }
    }

    /** La foto dritta e non più grande di [max] punti sul lato lungo. */
    fun carica(ctx: Context, uri: Uri, max: Int): Bitmap {
        val cr = ctx.contentResolver
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, o) }
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= max) s *= 2
        val b = cr.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) } ?: error("immagine non leggibile")
        val rot = runCatching { cr.openInputStream(uri)!!.use { ExifInterface(it).rotationDegrees } }.getOrDefault(0)
        val f = minOf(1f, max.toFloat() / maxOf(b.width, b.height))
        return if (rot == 0 && f == 1f) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postScale(f, f); postRotate(rot.toFloat()) }, true)
    }
}

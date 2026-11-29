package it.backlog.app.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.provider.DocumentsContract
import androidx.exifinterface.media.ExifInterface
import it.backlog.core.exportBackup
import it.backlog.core.BROWSER_UA
import it.backlog.app.BacklogApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.OffsetDateTime

/** Backup automatico in una cartella scelta dall'utente (Download, una cartella di Google Drive, una scheda SD…). */
object AutoBackup {
    private const val PREFIX = "backlog-auto-"
    private const val KEEP = 8

    fun setFolder(ctx: Context, repo: Repo, tree: Uri?) {
        val cr = ctx.contentResolver
        repo.backupFolder?.let { old ->
            runCatching { cr.releasePersistableUriPermission(Uri.parse(old), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        }
        if (tree != null) cr.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        repo.backupFolder = tree?.toString()
    }

    /** Scrive il backup del giorno (sostituendo quello dello stesso giorno) e tiene solo gli ultimi [KEEP]. -> nome file */
    suspend fun run(ctx: Context, repo: Repo): String = withContext(Dispatchers.IO) {
        val tree = Uri.parse(repo.backupFolder ?: error("Nessuna cartella scelta"))
        val cr = ctx.contentResolver
        val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(root))
        val existing = ArrayList<Pair<String, String>>() // (nome, documentId)
        cr.query(children, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val n = c.getString(0) ?: continue
                if (n.startsWith(PREFIX) && n.endsWith(".json")) existing += n to c.getString(1)
            }
        }
        val name = "$PREFIX${LocalDate.now()}.json"
        existing.filter { it.first == name }.forEach { DocumentsContract.deleteDocument(cr, DocumentsContract.buildDocumentUriUsingTree(tree, it.second)) }
        val doc = DocumentsContract.createDocument(cr, root, "application/json", name) ?: error("Impossibile creare il file")
        val guide = (ctx.applicationContext as BacklogApp).guide.all()
        val text = exportBackup(repo.allGames(), repo.obiettivo, OffsetDateTime.now().toString(), guide)
        cr.openOutputStream(doc, "wt")!!.use { it.write(text.toByteArray()) }
        existing.filter { it.first != name }.sortedByDescending { it.first }.drop(KEEP - 1).forEach {
            runCatching { DocumentsContract.deleteDocument(cr, DocumentsContract.buildDocumentUriUsingTree(tree, it.second)) }
        }
        repo.lastAutoBackup = OffsetDateTime.now().toString()
        name
    }
}

/** Copertine scelte dalla galleria o scattate con la fotocamera: ridotte e salvate nella memoria dell'app. */
object LocalCovers {
    fun dir(ctx: Context) = File(ctx.filesDir, "copertine").apply { mkdirs() }

    fun isLocal(url: String?) = url?.startsWith("file://") == true

    /** -> indirizzo "file://..." della copertina salvata */
    suspend fun save(ctx: Context, src: Uri, gameId: String): String = withContext(Dispatchers.IO) {
        val cr = ctx.contentResolver
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(src)!!.use { BitmapFactory.decodeStream(it, null, opts) }
        var sample = 1
        while (maxOf(opts.outWidth, opts.outHeight) / (sample * 2) >= 800) sample *= 2
        val bmp0 = cr.openInputStream(src)!!.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            ?: error("Immagine non leggibile")
        val rot = runCatching { cr.openInputStream(src)!!.use { ExifInterface(it).rotationDegrees } }.getOrDefault(0)
        val bmp = if (rot != 0) Bitmap.createBitmap(bmp0, 0, 0, bmp0.width, bmp0.height, Matrix().apply { postRotate(rot.toFloat()) }, true) else bmp0
        val scale = 800f / maxOf(bmp.width, bmp.height)
        val out = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
        val safe = gameId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        dir(ctx).listFiles()?.filter { it.name.startsWith("$safe-") }?.forEach { it.delete() }
        val f = File(dir(ctx), "$safe-${System.currentTimeMillis()}.jpg")
        f.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        "file://" + f.absolutePath
    }

    fun delete(url: String?) {
        if (isLocal(url)) runCatching { File(url!!.removePrefix("file://")).delete() }
    }
}

/** Immagini delle mappe personali: copiate nella memoria dell'app (così restano anche se cancelli lo screenshot). */
object MapImages {
    private const val MAX = 4096
    fun dir(ctx: Context) = File(ctx.filesDir, "mappe").apply { mkdirs() }

    /** Screenshot o foto dalla galleria. -> "file://…" */
    suspend fun fromUri(ctx: Context, src: Uri, id: String): String = withContext(Dispatchers.IO) {
        val cr = ctx.contentResolver
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(src)!!.use { BitmapFactory.decodeStream(it, null, opts) }
        var sample = 1
        while (maxOf(opts.outWidth, opts.outHeight) / sample > MAX) sample *= 2
        val bmp0 = cr.openInputStream(src)!!.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            ?: error("Immagine non leggibile")
        val rot = runCatching { cr.openInputStream(src)!!.use { ExifInterface(it).rotationDegrees } }.getOrDefault(0)
        val bmp = if (rot != 0) Bitmap.createBitmap(bmp0, 0, 0, bmp0.width, bmp0.height, Matrix().apply { postRotate(rot.toFloat()) }, true) else bmp0
        val f = File(dir(ctx), "$id.jpg")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        "file://" + f.absolutePath
    }

    /** Immagine della wiki, scaricata una volta e tenuta nell'app (si vede anche offline). */
    suspend fun download(ctx: Context, client: okhttp3.OkHttpClient, url: String, id: String): String = withContext(Dispatchers.IO) {
        val ext = url.substringBefore('?').substringAfterLast('.', "png").lowercase().take(4).filter { it.isLetter() }.ifEmpty { "png" }
        val f = File(dir(ctx), "$id.$ext")
        client.newCall(okhttp3.Request.Builder().url(url).header("User-Agent", BROWSER_UA).build()).execute().use { r ->
            if (!r.isSuccessful) error("HTTP ${r.code}")
            f.outputStream().use { out -> r.body!!.byteStream().copyTo(out) }
        }
        "file://" + f.absolutePath
    }

    fun exists(url: String) = !url.startsWith("file://") || File(url.removePrefix("file://")).exists()
    fun delete(url: String) { if (url.startsWith("file://")) runCatching { File(url.removePrefix("file://")).delete() } }
}

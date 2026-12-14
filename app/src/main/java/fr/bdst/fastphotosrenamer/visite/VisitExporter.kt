package fr.bdst.fastphotosrenamer.visite

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import fr.bdst.fastphotosrenamer.export.PhotoExcelExporter
import fr.bdst.fastphotosrenamer.export.XlsxPhotoSheetWriter
import fr.bdst.fastphotosrenamer.utils.MediaScannerHelper
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Réexporte l'onglet Photo d'un dossier de visite.
 *
 * - Une ligne par photo, dans l'ordre des numéros ; un numéro supprimé n'a pas de ligne.
 * - Une photo importée du rapport et jamais remplacée ressort telle quelle :
 *   même image (déjà réduite et datée) et même horodatage qu'à l'origine.
 * - Une photo ajoutée ou remplacée est réduite et datée comme dans l'export habituel,
 *   avec sa propre date de prise de vue.
 */
object VisitExporter {

    private const val TAG = "VisitExporter"
    private const val PREFIX = "Prise le :"

    fun export(
        context: Context,
        dir: File,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): PhotoExcelExporter.Result {
        val visit = VisitFolder(dir)
        val state = visit.state()
        val photos = visit.photoFiles()
        if (photos.isEmpty()) throw PhotoExcelExporter.NoPhotosException(dir)

        val target = uniqueTarget(dir, state.reportName)
        val temp = File(dir, ".${target.name}.tmp")
        var written = 0
        try {
            temp.outputStream().buffered().use { out ->
                XlsxPhotoSheetWriter(out).use { writer ->
                    photos.forEachIndexed { index, file ->
                        try {
                            val record = state.findImported(file.length(), VisitState.crcOf(file))
                            writer.addPhoto(if (record != null) importedPhoto(file, record) else PhotoExcelExporter.preparePhoto(file))
                            written++
                        } catch (e: Exception) {
                            Log.e(TAG, "Photo ignorée : ${file.name}", e)
                        }
                        onProgress(index + 1, photos.size)
                    }
                }
            }
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = false)
                temp.delete()
            }
        } catch (e: Exception) {
            temp.delete()
            throw e
        }
        MediaScannerHelper.scanFile(context, target)
        return PhotoExcelExporter.Result(target, written)
    }

    /** Photo reprise du rapport : image et date d'origine, sans nouveau tampon. */
    private fun importedPhoto(file: File, record: VisitState.ImportedRecord): XlsxPhotoSheetWriter.Photo {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Image illisible" }
        val isJpeg = bounds.outMimeType == "image/jpeg"
        val bytes = if (isJpeg) file.readBytes() else toJpeg(file.readBytes())
            ?: throw IllegalStateException("Image illisible")
        val date = record.dateText.trim().let {
            if (it.startsWith(PREFIX, ignoreCase = true)) it.substring(PREFIX.length).trim() else it
        }
        return XlsxPhotoSheetWriter.Photo(
            id = file.nameWithoutExtension,
            jpeg = bytes,
            widthPx = bounds.outWidth,
            heightPx = bounds.outHeight,
            dateText = date
        )
    }

    /** Convertit une image (PNG du rapport, par exemple) en JPEG, sans la retoucher. */
    fun toJpeg(bytes: ByteArray, quality: Int = 92): ByteArray? {
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        return try {
            ByteArrayOutputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
                out.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }

    /** « <rapport> - Photo - 2026-12-14.xlsx », puis « … (2).xlsx », etc. */
    private fun uniqueTarget(dir: File, reportName: String): File {
        val report = VisitFolder.sanitize(reportName.substringBeforeLast('.')).ifEmpty { dir.name }
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.FRANCE).format(Date())
        val base = "$report - Photo - $day"
        var candidate = File(dir, "$base.xlsx")
        var n = 2
        while (candidate.exists()) {
            candidate = File(dir, "$base ($n).xlsx")
            n++
        }
        return candidate
    }
}

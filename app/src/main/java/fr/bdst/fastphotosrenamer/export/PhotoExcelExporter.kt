package fr.bdst.fastphotosrenamer.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import android.media.ExifInterface
import android.util.Log
import fr.bdst.fastphotosrenamer.utils.FilePathUtils
import fr.bdst.fastphotosrenamer.utils.MediaScannerHelper
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Exporte les photos d'un dossier dans un nouveau fichier Excel (onglet « Photo »),
 * sur le modèle de la macro VBA « NouvellePhoto » :
 * - une ligne par photo, triées par nom (ordre naturel : 2 avant 10)
 * - ID = nom de la photo sans extension
 * - date de prise de vue (EXIF) incrustée en bas à gauche de l'image, en blanc ombré de noir,
 *   et recopiée dans la colonne Horodatage (« Prise le : … »)
 *
 * Les photos d'origine ne sont jamais modifiées : l'image horodatée n'existe que dans le fichier Excel.
 */
object PhotoExcelExporter {

    private const val TAG = "PhotoExcelExporter"

    /** Largeur maximale des images placées dans Excel, pour garder un fichier léger. */
    private const val MAX_IMAGE_WIDTH_PX = 1600
    private const val JPEG_QUALITY = 85

    // Repères de la macro (System.Drawing, Arial 18 pt gras = 24 px, x = 20, y = hauteur - 50,
    // ombre décalée de 2 px), exprimés pour l'image d'origine en pleine résolution.
    private const val TEXT_SIZE_PX = 24f
    private const val TEXT_X_PX = 20f
    private const val TEXT_BOTTOM_MARGIN_PX = 50f
    private const val SHADOW_OFFSET_PX = 2f

    data class Result(val file: File, val photoCount: Int)

    class NoPhotosException(folder: File) : Exception("Aucune photo dans ${folder.name}")

    /**
     * Crée le fichier Excel dans [folder]. À appeler hors du thread principal.
     * @param onProgress appelé avec (photos traitées, total)
     */
    fun export(
        context: Context,
        folder: File,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Result {
        val photos = listPhotos(folder)
        if (photos.isEmpty()) throw NoPhotosException(folder)

        val target = uniqueTarget(folder)
        val temp = File(folder, ".${target.name}.tmp")
        try {
            temp.outputStream().buffered().use { out ->
                XlsxPhotoSheetWriter(out).use { writer ->
                    photos.forEachIndexed { index, file ->
                        try {
                            writer.addPhoto(preparePhoto(file))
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
        return Result(target, photos.size)
    }

    /** Photos du dossier (pas les sous-dossiers), triées par nom dans l'ordre naturel. */
    fun listPhotos(folder: File): List<File> =
        (folder.listFiles() ?: emptyArray())
            .filter { it.isFile && it.length() > 0 && isSupportedImage(it.name) && !FilePathUtils.isTrashFile(it.name) }
            .sortedWith { a, b -> naturalCompare(a.nameWithoutExtension, b.nameWithoutExtension) }

    // Formats que BitmapFactory sait lire partout (le HEIC n'est lu qu'à partir d'Android 9)
    private fun isSupportedImage(name: String): Boolean {
        val n = name.lowercase()
        return n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp") ||
            (android.os.Build.VERSION.SDK_INT >= 28 && (n.endsWith(".heic") || n.endsWith(".heif")))
    }

    /** Nom du fichier : Photos_<dossier>.xlsx, puis Photos_<dossier> (2).xlsx, etc. */
    private fun uniqueTarget(folder: File): File {
        val base = "Photos_${folder.name}"
        var candidate = File(folder, "$base.xlsx")
        var n = 2
        while (candidate.exists()) {
            candidate = File(folder, "$base ($n).xlsx")
            n++
        }
        return candidate
    }

    internal fun preparePhoto(file: File): XlsxPhotoSheetWriter.Photo {
        val exif = try { ExifInterface(file.absolutePath) } catch (e: Exception) { null }
        val dateText = exifDate(exif) ?: fallbackDate(file)

        // Dimensions d'origine, puis décodage réduit pour ne pas saturer la mémoire
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Image illisible" }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= MAX_IMAGE_WIDTH_PX) sample *= 2
        val decoded = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample; inMutable = true }
        ) ?: throw IllegalStateException("Image illisible")
        val decodedWidth = decoded.width

        // Redresser selon l'orientation EXIF, puis réduire à la largeur maximale
        var bitmap = rotateIfNeeded(decoded, exif)
        val originalWidth = if (bitmap.width == decodedWidth) bounds.outWidth else bounds.outHeight
        if (bitmap.width > MAX_IMAGE_WIDTH_PX) {
            val h = Math.round(bitmap.height * MAX_IMAGE_WIDTH_PX.toFloat() / bitmap.width)
            val scaled = Bitmap.createScaledBitmap(bitmap, MAX_IMAGE_WIDTH_PX, h, true)
            if (scaled !== bitmap) bitmap.recycle()
            bitmap = scaled
        }
        if (!bitmap.isMutable) {
            val copy = bitmap.copy(Bitmap.Config.ARGB_8888, true)
            bitmap.recycle()
            bitmap = copy
        }

        // Même rendu que la macro, à la même échelle par rapport à la photo d'origine
        stampDate(bitmap, dateText, bitmap.width.toFloat() / originalWidth)

        val bytes = ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            out.toByteArray()
        }
        val photo = XlsxPhotoSheetWriter.Photo(
            id = file.nameWithoutExtension,
            jpeg = bytes,
            widthPx = bitmap.width,
            heightPx = bitmap.height,
            dateText = dateText
        )
        bitmap.recycle()
        return photo
    }

    private fun stampDate(bitmap: Bitmap, text: String, scale: Float) {
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = TEXT_SIZE_PX * scale
        }
        val x = TEXT_X_PX * scale
        // System.Drawing place le haut du texte en y ; Android attend la ligne de base
        val baseline = bitmap.height - TEXT_BOTTOM_MARGIN_PX * scale - paint.ascent()
        val shadow = SHADOW_OFFSET_PX * scale
        paint.color = Color.BLACK
        canvas.drawText(text, x + shadow, baseline + shadow, paint)
        paint.color = Color.WHITE
        canvas.drawText(text, x, baseline, paint)
    }

    private fun rotateIfNeeded(bitmap: Bitmap, exif: ExifInterface?): Bitmap {
        val orientation = exif?.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            ?: ExifInterface.ORIENTATION_NORMAL
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
            else -> return bitmap
        }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    /** Date de prise de vue EXIF au format « jj/mm/aaaa hh:mm », comme l'affiche Windows. */
    private fun exifDate(exif: ExifInterface?): String? {
        val raw = exif?.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
            ?: exif?.getAttribute(ExifInterface.TAG_DATETIME)
            ?: return null
        return try {
            val parsed = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(raw.trim()) ?: return null
            SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE).format(parsed)
        } catch (e: Exception) {
            null
        }
    }

    /** Sans date EXIF, la macro utilise l'heure actuelle ; ici on prend la date du fichier. */
    private fun fallbackDate(file: File): String =
        SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.FRANCE).format(Date(file.lastModified()))

    /** Compare deux noms en traitant les suites de chiffres comme des nombres. */
    fun naturalCompare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                val si = i
                val sj = j
                while (i < a.length && a[i].isDigit()) i++
                while (j < b.length && b[j].isDigit()) j++
                val na = a.substring(si, i).trimStart('0')
                val nb = b.substring(sj, j).trimStart('0')
                if (na.length != nb.length) return na.length - nb.length
                val c = na.compareTo(nb)
                if (c != 0) return c
            } else {
                val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (c != 0) return c
                i++
                j++
            }
        }
        return (a.length - i) - (b.length - j)
    }
}

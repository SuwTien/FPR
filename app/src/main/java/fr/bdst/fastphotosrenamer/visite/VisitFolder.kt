package fr.bdst.fastphotosrenamer.visite

import fr.bdst.fastphotosrenamer.visite.VisitState.Mode
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Un dossier de visite : les photos (nommées par leur numéro) + le fichier d'état.
 *
 * Règles du mode figé (règles du service) :
 * - ajouter = plus grand numéro présent dans le dossier + 1 ;
 * - remplacer = même numéro ;
 * - supprimer = le numéro devient un trou (seul le dernier numéro peut être redonné) ;
 * - pas de changement de numéro (réservé au mode édition).
 *
 * Les photos retirées ou remplacées vont dans le sous-dossier caché [VisitState.TRASH_DIR],
 * d'où une suppression peut être annulée.
 *
 * Aucune API Android : testable sur un JVM classique.
 */
class VisitFolder(val dir: File) {

    class RuleException(message: String) : Exception(message)

    val trashDir: File get() = File(dir, VisitState.TRASH_DIR)

    fun state(): VisitState = VisitState.load(dir)
        ?: throw IllegalStateException("${dir.name} n'est pas un dossier de visite")

    private fun save(state: VisitState) = VisitState.save(dir, state)

    /** Photos de la visite, dans l'ordre des numéros (2 avant 10). */
    fun photoFiles(): List<File> =
        (dir.listFiles() ?: emptyArray())
            .filter { it.isFile && !it.name.startsWith(".") && isImage(it.name) && it.length() > 0 }
            .sortedWith { a, b -> naturalCompare(a.nameWithoutExtension, b.nameWithoutExtension) }

    fun ids(): List<String> = photoFiles().map { it.nameWithoutExtension }

    fun fileOf(id: String): File? = photoFiles().firstOrNull { it.nameWithoutExtension == id }

    /**
     * Numéro que recevra la prochaine photo ajoutée : plus grand numéro présent dans le dossier + 1
     * (règle fixée par Ced le 14/12 : 1 à 7 présentes, la 8 supprimée → la suivante est la 8 ;
     * un trou au milieu, lui, n'est jamais rebouché).
     */
    fun nextNumber(): Int = maxNumber(ids()) + 1

    /** Numéros absents entre 1 et le plus grand présent (supprimés ou déjà manquants dans le rapport). */
    fun gaps(): List<Int> {
        val present = ids().mapNotNull { numberOf(it) }.toSet()
        val top = present.maxOrNull() ?: 0
        return (1..top).filter { it !in present }
    }

    /**
     * Ajoute une photo avec le numéro suivant. [write] remplit le fichier cible.
     * @return le numéro attribué
     */
    fun add(extension: String, write: (File) -> Unit): String {
        val state = state()
        val number = nextNumber()
        val target = File(dir, "$number.${cleanExt(extension)}")
        writeSafely(target, write)
        // Un numéro redonné n'est plus « supprimé » : sa photo en corbeille ne peut plus être rétablie
        save(state.copy(maxEverUsed = maxOf(state.maxEverUsed, number), deleted = state.deleted - number.toString()))
        return number.toString()
    }

    /** Remplace l'image d'une photo en gardant son numéro ; l'ancienne va à la corbeille. */
    fun replace(id: String, extension: String, write: (File) -> Unit) {
        val old = fileOf(id) ?: throw RuleException("La photo $id n'existe plus")
        val target = File(dir, "$id.${cleanExt(extension)}")
        val temp = File(dir, ".$id.remplacement.tmp")
        writeSafely(temp, write)
        moveToTrash(old)
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
    }

    /** Retire une photo : son numéro devient un trou. */
    fun delete(id: String) {
        val file = fileOf(id) ?: throw RuleException("La photo $id n'existe plus")
        val state = state()
        moveToTrash(file)
        val n = numberOf(id)
        save(
            state.copy(
                maxEverUsed = if (n != null) maxOf(state.maxEverUsed, n) else state.maxEverUsed,
                deleted = (state.deleted - id) + id
            )
        )
    }

    /** Numéros supprimés pendant la visite qu'on peut encore rétablir. */
    fun restorable(): List<String> {
        val present = ids().toSet()
        return state().deleted.filter { it !in present && lastTrashFile(it) != null }
    }

    /** Annule la suppression d'une photo : elle reprend son propre numéro. */
    fun restore(id: String) {
        if (fileOf(id) != null) throw RuleException("Le numéro $id est déjà utilisé")
        val trashed = lastTrashFile(id) ?: throw RuleException("La photo $id n'est plus dans la corbeille")
        val target = File(dir, "$id.${trashed.extension}")
        if (!trashed.renameTo(target)) {
            trashed.copyTo(target)
            trashed.delete()
        }
        val state = state()
        save(state.copy(deleted = state.deleted - id))
    }

    /** Change le numéro d'une photo. Réservé au mode édition. */
    fun renumber(id: String, newId: String) {
        val state = state()
        if (state.mode != Mode.EDIT) throw RuleException("En mode figé, les numéros ne changent pas")
        val clean = sanitize(newId)
        if (clean.isEmpty()) throw RuleException("Numéro vide")
        if (clean == id) return
        if (fileOf(clean) != null) throw RuleException("Le numéro $clean est déjà utilisé")
        val file = fileOf(id) ?: throw RuleException("La photo $id n'existe plus")
        val target = File(dir, "$clean.${file.extension}")
        if (!file.renameTo(target)) throw RuleException("Impossible de renommer la photo $id")
        val n = numberOf(clean)
        save(state.copy(maxEverUsed = if (n != null) maxOf(state.maxEverUsed, n) else state.maxEverUsed))
    }

    fun setMode(mode: Mode) {
        val state = state()
        // En repassant en figé, le plus grand numéro tient compte des changements faits en édition
        val max = maxOf(state.maxEverUsed, maxNumber(ids()))
        save(state.copy(mode = mode, maxEverUsed = max))
    }

    // ------------------------------------------------------------ Interne

    private fun moveToTrash(file: File) {
        trashDir.mkdirs()
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(Date())
        File(trashDir, ".nomedia").let { if (!it.exists()) it.createNewFile() }
        // Nom caché (point au début) : jamais affiché par la galerie ni par l'app
        val target = File(trashDir, ".${file.nameWithoutExtension}__$stamp.${file.extension}")
        if (!file.renameTo(target)) {
            file.copyTo(target, overwrite = true)
            if (!file.delete()) throw RuleException("Impossible de retirer ${file.name}")
        }
    }

    private fun lastTrashFile(id: String): File? =
        (trashDir.listFiles() ?: emptyArray())
            .filter { it.isFile && it.name.startsWith(".${id}__") }
            .maxByOrNull { it.name }

    private fun writeSafely(target: File, write: (File) -> Unit) {
        val temp = File(dir, ".${target.name}.tmp")
        try {
            write(temp)
            if (!temp.isFile || temp.length() == 0L) throw RuleException("Image vide")
            if (target.exists() && target.name != temp.name) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
        } finally {
            if (temp.exists() && temp != target) temp.delete()
        }
    }

    companion object {
        const val FOLDER_PREFIX = ""

        /**
         * Ouvre [dir] comme dossier de visite ; un dossier ordinaire (même vide) le devient :
         * son plus grand numéro actuel sert de point de départ.
         */
        fun ensure(dir: File, createdAt: String = ""): VisitFolder {
            if (!VisitState.isVisitFolder(dir)) {
                val folder = VisitFolder(dir)
                VisitState.save(dir, VisitState(reportName = dir.name, sheetName = "Photo", importedAt = createdAt,
                    maxEverUsed = maxNumber(folder.ids())))
            }
            return VisitFolder(dir)
        }

        fun numberOf(id: String): Int? = id.trim().toIntOrNull()?.takeIf { it > 0 }

        fun maxNumber(ids: List<String>): Int = ids.mapNotNull { numberOf(it) }.maxOrNull() ?: 0

        fun isImage(name: String): Boolean {
            val n = name.lowercase()
            return n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp") ||
                n.endsWith(".heic") || n.endsWith(".heif")
        }

        private fun cleanExt(ext: String): String {
            val e = ext.lowercase().trimStart('.')
            return if (e.isEmpty() || e == "jpeg") "jpg" else e
        }

        /** Retire les caractères interdits dans un nom de fichier. */
        fun sanitize(id: String): String =
            id.trim().replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trimStart('.')

        /**
         * Crée un dossier de visite dans [parent] à partir de l'onglet Photo lu dans un rapport.
         * [toJpeg] convertit une image d'un autre format en JPEG (null = garder l'image telle quelle).
         */
        fun createFromImport(
            parent: File,
            reportName: String,
            result: XlsxPhotoSheetReader.Result,
            importedAt: String,
            toJpeg: (bytes: ByteArray, extension: String) -> ByteArray? = { _, _ -> null }
        ): VisitFolder {
            val base = FOLDER_PREFIX + sanitize(reportName.substringBeforeLast('.')).ifEmpty { "rapport" }
            var dir = File(parent, base)
            var k = 2
            while (dir.exists()) {
                dir = File(parent, "$base ($k)")
                k++
            }
            if (!dir.mkdirs()) throw IllegalStateException("Impossible de créer le dossier ${dir.name}")

            val used = mutableSetOf<String>()
            val records = mutableListOf<VisitState.ImportedRecord>()
            for (photo in result.photos) {
                var id = sanitize(photo.id).ifEmpty { "SansNumero_L${photo.row}" }
                if (id in used) {
                    var n = 2
                    while ("${id}_doublon$n" in used) n++
                    id = "${id}_doublon$n"
                }
                used += id
                val isJpeg = photo.extension == "jpg" || photo.extension == "jpeg"
                val bytes = if (isJpeg) photo.bytes else (toJpeg(photo.bytes, photo.extension) ?: photo.bytes)
                val ext = if (isJpeg || bytes !== photo.bytes) "jpg" else cleanExt(photo.extension)
                val file = File(dir, "$id.$ext")
                file.writeBytes(bytes)
                records += VisitState.ImportedRecord(file.length(), VisitState.crcOf(file), photo.dateText)
            }
            VisitState.save(
                dir,
                VisitState(
                    reportName = reportName,
                    sheetName = result.sheetName,
                    importedAt = importedAt,
                    mode = Mode.FIXED,
                    maxEverUsed = maxNumber(used.toList()),
                    imported = records
                )
            )
            return VisitFolder(dir)
        }

        /** Compare deux noms en traitant les suites de chiffres comme des nombres (2 avant 10). */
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
}

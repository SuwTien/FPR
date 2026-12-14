package fr.bdst.fastphotosrenamer.visite

import java.io.File
import java.util.zip.CRC32

/**
 * État d'une visite reprise, gardé dans le fichier caché [FILE_NAME] du dossier de visite.
 *
 * Les photos elles-mêmes sont les fichiers du dossier : leur nom (sans extension) est leur numéro.
 * Ce fichier ne garde que ce que le dossier ne dit pas :
 * - d'où vient la visite (rapport, onglet, date d'import) ;
 * - le mode (figé ou édition) ;
 * - le plus grand numéro jamais utilisé et les numéros supprimés (règles du mode figé) ;
 * - l'empreinte des photos importées, pour les réexporter telles quelles (déjà réduites et datées).
 *
 * Format texte simple, une information par ligne (clé=valeur), lisible sans outil.
 */
data class VisitState(
    val reportName: String,
    val sheetName: String,
    val importedAt: String,
    val mode: Mode = Mode.FIXED,
    val maxEverUsed: Int = 0,
    val deleted: List<String> = emptyList(),
    val imported: List<ImportedRecord> = emptyList()
) {
    enum class Mode(val code: String, val label: String) {
        FIXED("fige", "figé"),
        EDIT("edition", "édition");

        companion object {
            fun fromCode(code: String) = values().firstOrNull { it.code == code } ?: FIXED
        }
    }

    /** Empreinte d'une photo importée du rapport, avec son horodatage d'origine. */
    data class ImportedRecord(val size: Long, val crc: Long, val dateText: String)

    fun findImported(size: Long, crc: Long): ImportedRecord? =
        imported.firstOrNull { it.size == size && it.crc == crc }

    fun serialize(): String = buildString {
        appendLine("# Fast Photos Renamer - visite reprise (ne pas modifier à la main)")
        appendLine("version=1")
        appendLine("rapport=${escape(reportName)}")
        appendLine("onglet=${escape(sheetName)}")
        appendLine("importe_le=${escape(importedAt)}")
        appendLine("mode=${mode.code}")
        appendLine("plus_grand_numero=$maxEverUsed")
        for (d in deleted) appendLine("supprime=${escape(d)}")
        for (r in imported) appendLine("importee=${r.size};${r.crc};${escape(r.dateText)}")
    }

    companion object {
        const val FILE_NAME = ".visite_fpr.txt"
        const val TRASH_DIR = ".corbeille"

        fun parse(text: String): VisitState {
            var report = ""
            var sheet = ""
            var at = ""
            var mode = Mode.FIXED
            var max = 0
            val deleted = mutableListOf<String>()
            val imported = mutableListOf<ImportedRecord>()
            for (line in text.lineSequence()) {
                if (line.isBlank() || line.startsWith("#")) continue
                val key = line.substringBefore('=')
                val value = line.substringAfter('=', "")
                when (key) {
                    "rapport" -> report = unescape(value)
                    "onglet" -> sheet = unescape(value)
                    "importe_le" -> at = unescape(value)
                    "mode" -> mode = Mode.fromCode(value)
                    "plus_grand_numero" -> max = value.toIntOrNull() ?: 0
                    "supprime" -> deleted += unescape(value)
                    "importee" -> {
                        val parts = value.split(';', limit = 3)
                        val size = parts.getOrNull(0)?.toLongOrNull()
                        val crc = parts.getOrNull(1)?.toLongOrNull()
                        if (size != null && crc != null) imported += ImportedRecord(size, crc, unescape(parts.getOrElse(2) { "" }))
                    }
                }
            }
            return VisitState(report, sheet, at, mode, max, deleted, imported)
        }

        fun stateFile(folder: File) = File(folder, FILE_NAME)

        fun isVisitFolder(folder: File) = stateFile(folder).isFile

        fun load(folder: File): VisitState? =
            stateFile(folder).takeIf { it.isFile }?.let { parse(it.readText(Charsets.UTF_8)) }

        /** Écrit l'état sans risque de fichier à moitié écrit (fichier temporaire puis renommage). */
        fun save(folder: File, state: VisitState) {
            val target = stateFile(folder)
            val temp = File(folder, "$FILE_NAME.tmp")
            temp.writeText(state.serialize(), Charsets.UTF_8)
            if (!temp.renameTo(target)) {
                target.writeText(state.serialize(), Charsets.UTF_8)
                temp.delete()
            }
        }

        fun crcOf(file: File): Long {
            val crc = CRC32()
            file.inputStream().buffered().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    crc.update(buf, 0, n)
                }
            }
            return crc.value
        }

        private fun escape(s: String) = s.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "")
        private fun unescape(s: String): String {
            val sb = StringBuilder()
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '\\' && i + 1 < s.length) {
                    sb.append(if (s[i + 1] == 'n') '\n' else s[i + 1])
                    i += 2
                } else {
                    sb.append(c)
                    i++
                }
            }
            return sb.toString()
        }
    }
}

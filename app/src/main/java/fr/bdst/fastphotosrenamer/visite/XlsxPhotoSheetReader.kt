package fr.bdst.fastphotosrenamer.visite

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.File
import java.io.FileInputStream
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Lit l'onglet « Photo » d'un rapport Excel (.xlsx) pour « Reprendre une visite ».
 *
 * Un .xlsx est une archive zip. On suit les liens :
 * workbook.xml → feuille → dessin (drawing) → images de xl/media.
 * Chaque image est rattachée à la ligne où elle est posée (ancre du dessin) ;
 * sur cette ligne, la colonne A donne le numéro (ID) et la colonne C l'horodatage.
 *
 * Les autres onglets ne sont jamais lus. Aucune API Android : testable sur un JVM classique.
 */
class XlsxPhotoSheetReader(private val file: File) {

    /** Une photo trouvée sur la feuille. [row] est la ligne Excel (à partir de 1). */
    class ImportedPhoto(
        val row: Int,
        val id: String,
        val dateText: String,
        val bytes: ByteArray,
        /** Extension du fichier image dans l'archive, en minuscules (jpeg, jpg, png…). */
        val extension: String
    )

    class Result(
        val sheetName: String,
        /** Photos dans l'ordre des lignes. */
        val photos: List<ImportedPhoto>,
        /** Anomalies à montrer à l'utilisateur (l'import continue malgré elles). */
        val warnings: List<String>
    )

    /** L'onglet demandé n'existe pas ; [sheetNames] liste les onglets du classeur. */
    class SheetNotFoundException(val sheetNames: List<String>) :
        Exception("Onglet « Photo » introuvable")

    /** Classeur chiffré (mot de passe à l'ouverture) ou fichier qui n'est pas un .xlsx. */
    class UnreadableWorkbookException(message: String) : Exception(message)

    /**
     * Lit l'onglet [sheetName], ou à défaut l'onglet nommé « Photo »
     * (sans tenir compte des majuscules, des accents ni des espaces).
     */
    fun read(sheetName: String? = null): Result {
        checkIsZip()
        ZipFile(file).use { zip ->
            val reader = Reader(zip)
            return reader.read(sheetName)
        }
    }

    /** Liste les noms des onglets du classeur. */
    fun sheetNames(): List<String> {
        checkIsZip()
        ZipFile(file).use { zip -> return Reader(zip).sheets().map { it.first } }
    }

    private fun checkIsZip() {
        val head = ByteArray(4)
        val n = FileInputStream(file).use { it.read(head) }
        if (n < 4) throw UnreadableWorkbookException("Fichier vide ou illisible")
        // Un classeur protégé à l'ouverture est un fichier OLE (D0 CF 11 E0), pas un zip
        if (head[0] == 0xD0.toByte() && head[1] == 0xCF.toByte() && head[2] == 0x11.toByte() && head[3] == 0xE0.toByte()) {
            throw UnreadableWorkbookException(
                "Ce classeur est protégé par un mot de passe à l'ouverture (ou c'est un ancien .xls). " +
                    "Enregistre-le en .xlsx sans mot de passe d'ouverture, puis recommence."
            )
        }
        if (head[0] != 'P'.code.toByte() || head[1] != 'K'.code.toByte()) {
            throw UnreadableWorkbookException("Ce fichier n'est pas un classeur Excel .xlsx")
        }
    }

    private class Reader(private val zip: ZipFile) {

        private val warnings = mutableListOf<String>()

        /** (nom de l'onglet, chemin de la feuille dans l'archive) */
        fun sheets(): List<Pair<String, String>> {
            val workbookPath = "xl/workbook.xml"
            val workbook = parse(workbookPath)
                ?: throw UnreadableWorkbookException("Ce fichier n'est pas un classeur Excel .xlsx")
            val rels = relationships(workbookPath)
            return children(workbook.documentElement, "sheets").flatMap { children(it, "sheet") }.mapNotNull { sheet ->
                val name = sheet.getAttribute("name")
                val rid = attrNs(sheet, "id")
                val target = rels[rid] ?: return@mapNotNull null
                name to target
            }
        }

        fun read(wanted: String?): Result {
            val sheets = sheets()
            val match = if (wanted != null) {
                sheets.firstOrNull { it.first == wanted }
            } else {
                sheets.firstOrNull { normalizeName(it.first) == "photo" }
                    ?: sheets.firstOrNull { normalizeName(it.first) == "photos" }
            } ?: throw SheetNotFoundException(sheets.map { it.first })

            val (sheetName, sheetPath) = match
            val sheet = parse(sheetPath) ?: throw UnreadableWorkbookException("Onglet « $sheetName » illisible")
            val sharedStrings = readSharedStrings()
            val cells = readCells(sheet, sharedStrings)
            val rowHeights = readRowHeights(sheet)

            val sheetRels = relationships(sheetPath)
            val drawingPaths = elements(sheet.documentElement, "drawing").mapNotNull { sheetRels[attrNs(it, "id")] }

            val found = mutableListOf<Pair<Int, Pair<String, String>>>() // ligne → (chemin image, extension)
            for (drawingPath in drawingPaths) {
                val drawing = parse(drawingPath) ?: continue
                val drawingRels = relationships(drawingPath)
                for (anchor in anchors(drawing.documentElement)) {
                    val row0 = anchorRow(anchor, rowHeights) ?: continue
                    for (pic in elements(anchor, "pic")) {
                        val blip = elements(pic, "blip").firstOrNull() ?: continue
                        val imagePath = drawingRels[attrNs(blip, "embed")] ?: continue
                        val ext = imagePath.substringAfterLast('.', "").lowercase()
                        found += (row0 + 1) to (imagePath to ext)
                    }
                }
            }
            if (sheet.getElementsByTagNameNS("*", "picture").length > 0 && found.isEmpty()) {
                warnings += "Les images semblent placées dans les cellules (fonction récente d'Excel) : elles ne sont pas encore reprises."
            }

            val photos = mutableListOf<ImportedPhoto>()
            val rowsSeen = mutableMapOf<Int, Int>()
            for ((row, image) in found.sortedBy { it.first }) {
                val entry = zip.getEntry(image.first)
                if (entry == null) {
                    warnings += "Ligne $row : image introuvable dans le fichier (${image.first})."
                    continue
                }
                val bytes = zip.getInputStream(entry).use { it.readBytes() }
                val count = (rowsSeen[row] ?: 0) + 1
                rowsSeen[row] = count
                if (count > 1) warnings += "Ligne $row : plusieurs images sur la même ligne."
                val id = cells["A$row"]?.trim().orEmpty()
                if (id.isEmpty()) warnings += "Ligne $row : image sans numéro en colonne A."
                photos += ImportedPhoto(
                    row = row,
                    id = id,
                    dateText = cells["C$row"]?.trim().orEmpty(),
                    bytes = bytes,
                    extension = image.second
                )
            }
            val duplicates = photos.map { it.id }.filter { it.isNotEmpty() }.groupingBy { it }.eachCount().filter { it.value > 1 }
            for ((id, n) in duplicates) warnings += "Le numéro $id apparaît $n fois."

            return Result(sheetName, photos, warnings)
        }

        // ------------------------------------------------------------ Ancres

        private fun anchors(root: Element): List<Element> =
            childElements(root).filter { it.localName in ANCHOR_NAMES }

        /** Ligne (à partir de 0) où l'image est posée. */
        private fun anchorRow(anchor: Element, rowHeights: RowHeights): Int? {
            if (anchor.localName == "absoluteAnchor") {
                val pos = children(anchor, "pos").firstOrNull() ?: return null
                val yEmu = pos.getAttribute("y").toLongOrNull() ?: return null
                return rowHeights.rowAt(yEmu)
            }
            val from = children(anchor, "from").firstOrNull() ?: return null
            return children(from, "row").firstOrNull()?.textContent?.trim()?.toIntOrNull()
        }

        private class RowHeights(val defaultPt: Double, val custom: Map<Int, Double>) {
            /** Ligne (à partir de 0) qui contient la position verticale [yEmu]. */
            fun rowAt(yEmu: Long): Int {
                var top = 0.0
                var row = 0
                val y = yEmu / EMU_PER_PT
                while (row < 1_048_576) {
                    val h = custom[row + 1] ?: defaultPt
                    if (y < top + h) return row
                    top += h
                    row++
                }
                return row
            }
        }

        private fun readRowHeights(sheet: Document): RowHeights {
            val format = elements(sheet.documentElement, "sheetFormatPr").firstOrNull()
            val default = format?.getAttribute("defaultRowHeight")?.toDoubleOrNull() ?: 15.0
            val custom = mutableMapOf<Int, Double>()
            for (row in elements(sheet.documentElement, "row")) {
                val r = row.getAttribute("r").toIntOrNull() ?: continue
                val ht = row.getAttribute("ht").toDoubleOrNull() ?: continue
                custom[r] = ht
            }
            return RowHeights(default, custom)
        }

        // ------------------------------------------------------------ Cellules

        private fun readSharedStrings(): List<String> {
            val doc = parse("xl/sharedStrings.xml") ?: return emptyList()
            return children(doc.documentElement, "si").map { richText(it) }
        }

        /** Texte d'une chaîne, y compris les morceaux mis en forme, sans les annotations phonétiques. */
        private fun richText(e: Element): String = buildString {
            fun walk(n: Element) {
                for (child in childElements(n)) {
                    when (child.localName) {
                        "t" -> append(child.textContent)
                        "rPh" -> Unit
                        else -> walk(child)
                    }
                }
            }
            walk(e)
        }

        /** Valeurs affichables des colonnes A et C, par référence de cellule (« A4 »). */
        private fun readCells(sheet: Document, shared: List<String>): Map<String, String> {
            val result = mutableMapOf<String, String>()
            for (c in elements(sheet.documentElement, "c")) {
                val ref = c.getAttribute("r")
                if (!(ref.startsWith("A") || ref.startsWith("C")) || ref.length < 2 || !ref[1].isDigit()) continue
                val type = c.getAttribute("t")
                val value = when (type) {
                    "s" -> children(c, "v").firstOrNull()?.textContent?.trim()?.toIntOrNull()?.let { shared.getOrNull(it) }
                    "inlineStr" -> children(c, "is").firstOrNull()?.let { richText(it) }
                    else -> children(c, "v").firstOrNull()?.textContent?.let { if (type.isEmpty() || type == "n") cleanNumber(it) else it }
                } ?: continue
                result[ref] = value
            }
            return result
        }

        // ------------------------------------------------------------ Archive

        private fun parse(path: String): Document? {
            val entry = zip.getEntry(path) ?: return null
            return zip.getInputStream(entry).use { input ->
                val factory = DocumentBuilderFactory.newInstance()
                factory.isNamespaceAware = true
                trySet { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                trySet { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
                trySet { factory.isExpandEntityReferences = false }
                factory.newDocumentBuilder().parse(input)
            }
        }

        /** Liens d'une partie : identifiant → chemin complet dans l'archive. */
        private fun relationships(partPath: String): Map<String, String> {
            val dir = partPath.substringBeforeLast('/', "")
            val name = partPath.substringAfterLast('/')
            val relsPath = if (dir.isEmpty()) "_rels/$name.rels" else "$dir/_rels/$name.rels"
            val doc = parse(relsPath) ?: return emptyMap()
            return children(doc.documentElement, "Relationship")
                .filter { it.getAttribute("TargetMode") != "External" }
                .associate { it.getAttribute("Id") to resolve(dir, it.getAttribute("Target")) }
        }
    }

    companion object {
        private const val EMU_PER_PT = 12700.0
        private val ANCHOR_NAMES = setOf("twoCellAnchor", "oneCellAnchor", "absoluteAnchor")

        /** « Photo », « PHOTOS », « Phôto » → « photo(s) ». */
        fun normalizeName(name: String): String =
            java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD)
                .replace(Regex("\\p{M}+"), "")
                .replace(Regex("\\s+"), "")
                .lowercase()

        /** Chemin cible d'un lien, relatif au dossier [baseDir] ou absolu (« /xl/... »). */
        fun resolve(baseDir: String, target: String): String {
            val parts = if (target.startsWith("/")) mutableListOf()
            else baseDir.split('/').filter { it.isNotEmpty() }.toMutableList()
            for (p in target.split('/')) {
                when (p) {
                    "", "." -> Unit
                    ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                    else -> parts += p
                }
            }
            return parts.joinToString("/")
        }

        /** « 3.0 » → « 3 », « 12 » → « 12 », le reste tel quel. */
        fun cleanNumber(raw: String): String {
            val s = raw.trim()
            val d = s.toDoubleOrNull() ?: return s
            return if (d == Math.floor(d) && !d.isInfinite() && Math.abs(d) < 1e15) d.toLong().toString() else s
        }

        private fun trySet(block: () -> Unit) {
            try { block() } catch (_: Exception) { }
        }

        private fun childElements(n: Node): List<Element> {
            val list = mutableListOf<Element>()
            val nodes = n.childNodes
            for (i in 0 until nodes.length) {
                val c = nodes.item(i)
                if (c is Element) list += c
            }
            return list
        }

        private fun children(n: Node, localName: String) = childElements(n).filter { it.localName == localName }

        private fun elements(root: Element, localName: String): List<Element> {
            val nl = root.getElementsByTagNameNS("*", localName)
            return (0 until nl.length).map { nl.item(it) as Element }
        }

        /** Attribut « r:id » / « r:embed » quel que soit le préfixe. */
        private fun attrNs(e: Element, localName: String): String {
            val attrs = e.attributes
            for (i in 0 until attrs.length) {
                val a = attrs.item(i)
                if (a.localName == localName && a.namespaceURI != null) return a.nodeValue
            }
            return e.getAttribute(localName)
        }
    }
}

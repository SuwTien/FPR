package fr.bdst.fastphotosrenamer.export

import java.io.Closeable
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Écrit un classeur Excel (.xlsx) contenant un seul onglet « Photo »,
 * avec la même mise en page que la macro VBA « FEUILLE PHOTO » :
 *
 * - A1:C1 fusionnées : « Annexes » (gras, 14, centré)
 * - A2:C2 fusionnées : « Photos des remarques complémentaires » (centré)
 * - Ligne 3 : en-têtes ID / Photo / Horodatage (gras, centrés, bordure basse)
 * - Colonnes : A = 5, B = 60, C = 30
 * - Une ligne par photo à partir de la ligne 4 : hauteur 235 pt, photo de 300 pt de large
 *   recadrée en haut et en bas à 225 pt maximum, décalée de 5 pt, ID et « Prise le : … »
 *   en gras centrés, bordures sur A:C
 * - Mise en page : portrait, zone d'impression A:C, 1 page en largeur
 * - Feuille protégée par mot de passe (contenu et scénarios), images non verrouillées
 *
 * Écrit en XML à la main (aucune bibliothèque externe) : les images sont écrites dans le zip
 * au fur et à mesure pour ne pas garder toutes les photos en mémoire.
 * Ce fichier n'utilise aucune API Android, il peut être testé sur un JVM classique.
 */
class XlsxPhotoSheetWriter(
    output: OutputStream,
    private val sheetPassword: String? = DEFAULT_SHEET_PASSWORD
) : Closeable {

    /**
     * Une photo à placer dans l'onglet.
     * @param id identifiant affiché en colonne A (le nom de la photo sans extension)
     * @param jpeg l'image JPEG (déjà horodatée)
     * @param widthPx largeur de l'image en pixels
     * @param heightPx hauteur de l'image en pixels
     * @param dateText date affichée après « Prise le : »
     */
    class Photo(
        val id: String,
        val jpeg: ByteArray,
        val widthPx: Int,
        val heightPx: Int,
        val dateText: String
    )

    private class Placed(val id: String, val widthPx: Int, val heightPx: Int, val dateText: String)

    private val zip = ZipOutputStream(output)
    private val placed = mutableListOf<Placed>()
    private var finished = false

    /** Ajoute une photo sur la ligne suivante. */
    fun addPhoto(photo: Photo) {
        check(!finished) { "Classeur déjà terminé" }
        require(photo.widthPx > 0 && photo.heightPx > 0) { "Dimensions invalides" }
        val index = placed.size + 1
        zip.putNextEntry(ZipEntry("xl/media/image$index.jpeg"))
        zip.write(photo.jpeg)
        zip.closeEntry()
        placed += Placed(photo.id, photo.widthPx, photo.heightPx, photo.dateText)
    }

    val photoCount: Int get() = placed.size

    /** Écrit les parties XML et ferme le fichier. */
    override fun close() {
        if (finished) return
        finished = true
        put("[Content_Types].xml", contentTypes())
        put("_rels/.rels", rootRels())
        put("docProps/app.xml", appProps())
        put("docProps/core.xml", coreProps())
        put("xl/workbook.xml", workbook())
        put("xl/_rels/workbook.xml.rels", workbookRels())
        put("xl/styles.xml", styles())
        put("xl/worksheets/sheet1.xml", sheet())
        if (placed.isNotEmpty()) {
            put("xl/worksheets/_rels/sheet1.xml.rels", sheetRels())
            put("xl/drawings/drawing1.xml", drawing())
            put("xl/drawings/_rels/drawing1.xml.rels", drawingRels())
        }
        zip.close()
    }

    private fun put(name: String, xml: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(xml.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    // ---------------------------------------------------------------- parties du paquet

    private fun contentTypes() = buildString {
        append(XML_HEAD)
        append("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">")
        append("<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>")
        append("<Default Extension=\"xml\" ContentType=\"application/xml\"/>")
        append("<Default Extension=\"jpeg\" ContentType=\"image/jpeg\"/>")
        append("<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>")
        append("<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>")
        append("<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>")
        if (placed.isNotEmpty()) {
            append("<Override PartName=\"/xl/drawings/drawing1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.drawing+xml\"/>")
        }
        append("<Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/>")
        append("<Override PartName=\"/docProps/app.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.extended-properties+xml\"/>")
        append("</Types>")
    }

    private fun rootRels() = XML_HEAD +
        "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
        "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>" +
        "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties\" Target=\"docProps/core.xml\"/>" +
        "<Relationship Id=\"rId3\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/extended-properties\" Target=\"docProps/app.xml\"/>" +
        "</Relationships>"

    private fun appProps() = XML_HEAD +
        "<Properties xmlns=\"http://schemas.openxmlformats.org/officeDocument/2006/extended-properties\">" +
        "<Application>FastPhotosRenamer</Application></Properties>"

    private fun coreProps() = XML_HEAD +
        "<cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\" " +
        "xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><dc:title>Photos</dc:title></cp:coreProperties>"

    private fun workbook() = XML_HEAD +
        "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" " +
        "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">" +
        "<sheets><sheet name=\"$SHEET_NAME\" sheetId=\"1\" r:id=\"rId1\"/></sheets>" +
        "<definedNames><definedName name=\"_xlnm.Print_Area\" localSheetId=\"0\">$SHEET_NAME!\$A:\$C</definedName></definedNames>" +
        "</workbook>"

    private fun workbookRels() = XML_HEAD +
        "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
        "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>" +
        "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>" +
        "</Relationships>"

    /**
     * Styles (index cellXfs) :
     * 0 normal, 1 titre (gras 14 centré), 2 sous-titre (centré),
     * 3 en-tête (gras centré, bordure basse), 4 donnée A/C (gras centré H+V, bordures),
     * 5 donnée B (bordures)
     */
    private fun styles() = XML_HEAD +
        "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">" +
        "<fonts count=\"3\">" +
        "<font><sz val=\"11\"/><name val=\"Calibri\"/><family val=\"2\"/></font>" +
        "<font><b/><sz val=\"11\"/><name val=\"Calibri\"/><family val=\"2\"/></font>" +
        "<font><b/><sz val=\"14\"/><name val=\"Calibri\"/><family val=\"2\"/></font>" +
        "</fonts>" +
        "<fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills>" +
        "<borders count=\"3\">" +
        "<border><left/><right/><top/><bottom/><diagonal/></border>" +
        "<border><left/><right/><top/><bottom style=\"thin\"><color auto=\"1\"/></bottom><diagonal/></border>" +
        "<border><left style=\"thin\"><color auto=\"1\"/></left><right style=\"thin\"><color auto=\"1\"/></right>" +
        "<top style=\"thin\"><color auto=\"1\"/></top><bottom style=\"thin\"><color auto=\"1\"/></bottom><diagonal/></border>" +
        "</borders>" +
        "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>" +
        "<cellXfs count=\"6\">" +
        "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>" +
        "<xf numFmtId=\"0\" fontId=\"2\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\" applyAlignment=\"1\"><alignment horizontal=\"center\"/></xf>" +
        "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyAlignment=\"1\"><alignment horizontal=\"center\"/></xf>" +
        "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"1\" xfId=\"0\" applyFont=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"center\"/></xf>" +
        "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"2\" xfId=\"0\" applyFont=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"center\" vertical=\"center\"/></xf>" +
        "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"2\" xfId=\"0\" applyBorder=\"1\"/>" +
        "</cellXfs>" +
        "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles>" +
        "</styleSheet>"

    private fun sheet() = buildString {
        val lastRow = FIRST_PHOTO_ROW + placed.size - 1
        append(XML_HEAD)
        append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" ")
        append("xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">")
        append("<sheetPr><pageSetUpPr fitToPage=\"1\"/></sheetPr>")
        append("<dimension ref=\"A1:C${maxOf(lastRow, 3)}\"/>")
        append("<sheetViews><sheetView workbookViewId=\"0\" tabSelected=\"1\"/></sheetViews>")
        append("<sheetFormatPr defaultRowHeight=\"15\"/>")
        append("<cols>")
        append("<col min=\"1\" max=\"1\" width=\"${excelWidth(COL_A_WIDTH)}\" customWidth=\"1\"/>")
        append("<col min=\"2\" max=\"2\" width=\"${excelWidth(COL_B_WIDTH)}\" customWidth=\"1\"/>")
        append("<col min=\"3\" max=\"3\" width=\"${excelWidth(COL_C_WIDTH)}\" customWidth=\"1\"/>")
        append("</cols>")
        append("<sheetData>")
        append("<row r=\"1\">${str("A1", "Annexes", 1)}${empty("B1", 1)}${empty("C1", 1)}</row>")
        append("<row r=\"2\">${str("A2", "Photos des remarques complémentaires", 2)}${empty("B2", 2)}${empty("C2", 2)}</row>")
        append("<row r=\"3\">${str("A3", "ID", 3)}${str("B3", "Photo", 3)}${str("C3", "Horodatage", 3)}</row>")
        placed.forEachIndexed { i, p ->
            val r = FIRST_PHOTO_ROW + i
            append("<row r=\"$r\" ht=\"$PHOTO_ROW_HEIGHT_PT\" customHeight=\"1\">")
            append(idCell("A$r", p.id))
            append(empty("B$r", 5))
            append(str("C$r", "Prise le : ${p.dateText}", 4))
            append("</row>")
        }
        append("</sheetData>")
        sheetPassword?.let {
            append("<sheetProtection password=\"${legacyPasswordHash(it)}\" sheet=\"1\" scenarios=\"1\"/>")
        }
        append("<mergeCells count=\"2\"><mergeCell ref=\"A1:C1\"/><mergeCell ref=\"A2:C2\"/></mergeCells>")
        append("<pageMargins left=\"0.7\" right=\"0.7\" top=\"0.75\" bottom=\"0.75\" header=\"0.3\" footer=\"0.3\"/>")
        append("<pageSetup paperSize=\"9\" orientation=\"portrait\" fitToWidth=\"1\" fitToHeight=\"0\"/>")
        if (placed.isNotEmpty()) append("<drawing r:id=\"rId1\"/>")
        append("</worksheet>")
    }

    private fun sheetRels() = XML_HEAD +
        "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
        "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/drawing\" Target=\"../drawings/drawing1.xml\"/>" +
        "</Relationships>"

    private fun drawingRels() = buildString {
        append(XML_HEAD)
        append("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">")
        for (i in 1..placed.size) {
            append("<Relationship Id=\"rId$i\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" Target=\"../media/image$i.jpeg\"/>")
        }
        append("</Relationships>")
    }

    /**
     * Reproduit FormaterPhoto : largeur 300 pt (proportions gardées), si la hauteur dépasse
     * 225 pt on rogne autant en haut qu'en bas, puis décalage de 5 pt dans la cellule B.
     * L'image est ancrée sur deux cellules (« déplacer et dimensionner avec les cellules »).
     */
    private fun drawing() = buildString {
        append(XML_HEAD)
        append("<xdr:wsDr xmlns:xdr=\"http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing\" ")
        append("xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" ")
        append("xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">")
        placed.forEachIndexed { i, p ->
            val n = i + 1
            val row0 = FIRST_PHOTO_ROW - 1 + i // index de ligne commençant à 0
            val fullHeightPt = PHOTO_WIDTH_PT * p.heightPx / p.widthPx
            val shownHeightPt = minOf(fullHeightPt, PHOTO_MAX_HEIGHT_PT)
            // Rognage haut/bas en millièmes de pourcent de l'image d'origine
            val cropEach = if (fullHeightPt > PHOTO_MAX_HEIGHT_PT) {
                Math.round((fullHeightPt - PHOTO_MAX_HEIGHT_PT) / 2.0 / fullHeightPt * 100000.0).toInt()
            } else 0
            val offset = pt(PHOTO_OFFSET_PT)
            val cx = pt(PHOTO_WIDTH_PT)
            val cy = pt(shownHeightPt)
            append("<xdr:twoCellAnchor editAs=\"twoCell\">")
            append("<xdr:from><xdr:col>1</xdr:col><xdr:colOff>$offset</xdr:colOff><xdr:row>$row0</xdr:row><xdr:rowOff>$offset</xdr:rowOff></xdr:from>")
            append("<xdr:to><xdr:col>1</xdr:col><xdr:colOff>${offset + cx}</xdr:colOff><xdr:row>$row0</xdr:row><xdr:rowOff>${offset + cy}</xdr:rowOff></xdr:to>")
            append("<xdr:pic><xdr:nvPicPr><xdr:cNvPr id=\"${n + 1}\" name=\"Photo $n\" descr=\"${xml(p.id)}\"/>")
            append("<xdr:cNvPicPr><a:picLocks noChangeAspect=\"1\"/></xdr:cNvPicPr></xdr:nvPicPr>")
            append("<xdr:blipFill><a:blip r:embed=\"rId$n\"/>")
            if (cropEach > 0) append("<a:srcRect t=\"$cropEach\" b=\"$cropEach\"/>")
            append("<a:stretch><a:fillRect/></a:stretch></xdr:blipFill>")
            append("<xdr:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"$cx\" cy=\"$cy\"/></a:xfrm>")
            append("<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></xdr:spPr></xdr:pic>")
            // Image non verrouillée (Locked = False et DrawingObjects:=False dans la macro)
            append("<xdr:clientData fLocksWithSheet=\"0\"/>")
            append("</xdr:twoCellAnchor>")
        }
        append("</xdr:wsDr>")
    }

    // ---------------------------------------------------------------- cellules

    private fun str(ref: String, text: String, style: Int) =
        "<c r=\"$ref\" s=\"$style\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${xml(text)}</t></is></c>"

    private fun empty(ref: String, style: Int) = "<c r=\"$ref\" s=\"$style\"/>"

    /** Un ID purement numérique est écrit comme un nombre, comme dans la macro. */
    private fun idCell(ref: String, id: String) =
        if (id.matches(Regex("\\d{1,15}"))) "<c r=\"$ref\" s=\"4\"><v>${id.toLong()}</v></c>"
        else str(ref, id, 4)

    companion object {
        const val SHEET_NAME = "Photo"
        /** Mot de passe de la feuille, identique à celui de la macro VBA. */
        const val DEFAULT_SHEET_PASSWORD = "2026-04"

        private const val XML_HEAD = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
        private const val FIRST_PHOTO_ROW = 4
        private const val COL_A_WIDTH = 5
        private const val COL_B_WIDTH = 60
        private const val COL_C_WIDTH = 30
        private const val PHOTO_ROW_HEIGHT_PT = 235
        private const val PHOTO_WIDTH_PT = 300.0
        private const val PHOTO_MAX_HEIGHT_PT = 225.0
        private const val PHOTO_OFFSET_PT = 5.0
        private const val EMU_PER_PT = 12700

        private fun pt(points: Double): Long = Math.round(points * EMU_PER_PT)

        /** Largeur stockée par Excel pour une largeur affichée de n caractères (police Calibri 11). */
        private fun excelWidth(chars: Int): Double =
            Math.floor((chars * 7.0 + 5.0) / 7.0 * 256.0) / 256.0

        private fun xml(s: String) = s
            .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

        /** Hachage « ancien format » utilisé par Excel pour le mot de passe de protection de feuille. */
        fun legacyPasswordHash(password: String): String {
            var hash = 0
            for (i in password.length - 1 downTo 0) {
                hash = ((hash shr 14) and 0x01) or ((hash shl 1) and 0x7fff)
                hash = hash xor password[i].code
            }
            hash = ((hash shr 14) and 0x01) or ((hash shl 1) and 0x7fff)
            hash = hash xor password.length
            hash = hash xor 0xCE4B
            return "%04X".format(hash)
        }
    }
}

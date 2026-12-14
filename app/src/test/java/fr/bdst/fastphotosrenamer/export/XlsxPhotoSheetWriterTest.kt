package fr.bdst.fastphotosrenamer.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

class XlsxPhotoSheetWriterTest {

    private fun entries(bytes: ByteArray): Map<String, String> {
        val out = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var e = zip.nextEntry
            while (e != null) {
                out[e.name] = zip.readBytes().toString(Charsets.UTF_8)
                e = zip.nextEntry
            }
        }
        return out
    }

    @Test
    fun passwordHashMatchesExcel() {
        // Valeur calculée par Excel / openpyxl pour le mot de passe de la macro
        assertEquals("DFB8", XlsxPhotoSheetWriter.legacyPasswordHash("2026-04"))
    }

    @Test
    fun writesPhotoSheetLikeTheMacro() {
        val buffer = ByteArrayOutputStream()
        XlsxPhotoSheetWriter(buffer).use { w ->
            w.addPhoto(XlsxPhotoSheetWriter.Photo("12", byteArrayOf(1, 2, 3), 4000, 3000, "14/12/2026 18:20"))
            w.addPhoto(XlsxPhotoSheetWriter.Photo("Toit", byteArrayOf(4), 3000, 4000, "14/12/2026 18:21"))
        }
        val files = entries(buffer.toByteArray())
        assertTrue(files.containsKey("xl/media/image1.jpeg"))
        assertTrue(files.containsKey("xl/media/image2.jpeg"))

        val sheet = files.getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheet.contains("Annexes"))
        assertTrue(sheet.contains("Photos des remarques complémentaires"))
        assertTrue(sheet.contains("<mergeCell ref=\"A1:C1\"/>"))
        assertTrue(sheet.contains("<row r=\"4\" ht=\"235\" customHeight=\"1\">"))
        assertTrue(sheet.contains("<v>12</v>"))
        assertTrue(sheet.contains("Prise le : 14/12/2026 18:21"))
        assertTrue(sheet.contains("<sheetProtection password=\"DFB8\""))
        assertTrue(files.getValue("xl/workbook.xml").contains("<sheet name=\"Photo\""))

        val drawing = files.getValue("xl/drawings/drawing1.xml")
        // 4:3 en 300 pt de large = 225 pt : pas de rognage ; 3:4 = 400 pt : rognage haut/bas
        assertEquals(1, Regex("<a:srcRect").findAll(drawing).count())
        assertTrue(drawing.contains("<a:srcRect t=\"21875\" b=\"21875\"/>"))
    }

    @Test
    fun naturalOrder() {
        val names = listOf("10", "2", "1", "Toit 3", "Toit 20")
        assertEquals(
            listOf("1", "2", "10", "Toit 3", "Toit 20"),
            names.sortedWith { a, b -> PhotoExcelExporter.naturalCompare(a, b) }
        )
    }
}

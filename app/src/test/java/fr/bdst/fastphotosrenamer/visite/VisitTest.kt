package fr.bdst.fastphotosrenamer.visite

import fr.bdst.fastphotosrenamer.export.XlsxPhotoSheetWriter
import fr.bdst.fastphotosrenamer.visite.VisitState.Mode
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class VisitTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun jpeg(tag: Int) = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), tag.toByte(), 1, 2, 3)

    /** Rapport fabriqué par l'export de l'app (même forme que la macro). */
    private fun reportFromWriter(vararg ids: String): File {
        val f = tmp.newFile("Rapport visite.xlsx")
        f.outputStream().use { out ->
            XlsxPhotoSheetWriter(out).use { w ->
                ids.forEachIndexed { i, id ->
                    w.addPhoto(XlsxPhotoSheetWriter.Photo(id, jpeg(i), 1600, 1200, "Prise le : 0$i/12/2026 10:00"))
                }
            }
        }
        return f
    }

    @Test
    fun readsPhotosWithTheirNumbersAndDates() {
        val result = XlsxPhotoSheetReader(reportFromWriter("1", "2", "4", "5")).read()
        assertEquals("Photo", result.sheetName)
        assertEquals(listOf("1", "2", "4", "5"), result.photos.map { it.id })
        assertEquals(listOf(4, 5, 6, 7), result.photos.map { it.row })
        assertArrayEquals(jpeg(2), result.photos[2].bytes)
        assertTrue(result.photos[0].dateText.contains("00/12/2026"))
        assertTrue(result.warnings.isEmpty())
    }

    /** Classeur à plusieurs onglets, textes partagés, ancre oneCell, image sans numéro. */
    @Test
    fun readsHandMadeWorkbook() {
        val f = tmp.newFile("multi.xlsx")
        ZipOutputStream(f.outputStream()).use { z ->
            fun put(name: String, s: String) { z.putNextEntry(ZipEntry(name)); z.write(s.toByteArray()); z.closeEntry() }
            put("xl/workbook.xml", """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Synthèse" sheetId="1" r:id="rId1"/><sheet name=" PHOTOS " sheetId="2" r:id="rId2"/></sheets></workbook>""")
            put("xl/_rels/workbook.xml.rels", """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="x" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="x" Target="/xl/worksheets/sheet2.xml"/></Relationships>""")
            put("xl/sharedStrings.xml", """<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><si><t>Prise le : 03/12/2026</t></si><si><r><t>7</t></r><r><t>b</t></r></si></sst>""")
            put("xl/worksheets/sheet1.xml", """<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"/>""")
            put("xl/worksheets/sheet2.xml", """<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheetData>
                <row r="4"><c r="A4"><v>3.0</v></c><c r="C4" t="s"><v>0</v></c></row>
                <row r="5"><c r="A5" t="s"><v>1</v></c></row>
                </sheetData><drawing r:id="rId1"/></worksheet>""")
            put("xl/worksheets/_rels/sheet2.xml.rels", """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="x" Target="../drawings/drawing1.xml"/></Relationships>""")
            put("xl/drawings/drawing1.xml", """<xdr:wsDr xmlns:xdr="http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                <xdr:oneCellAnchor><xdr:from><xdr:col>1</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>4</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:from><xdr:ext cx="1" cy="1"/><xdr:pic><xdr:blipFill><a:blip r:embed="rId2"/></xdr:blipFill></xdr:pic><xdr:clientData/></xdr:oneCellAnchor>
                <xdr:twoCellAnchor><xdr:from><xdr:col>1</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>3</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:from><xdr:to><xdr:col>2</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>3</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:to><xdr:pic><xdr:blipFill><a:blip r:embed="rId1"/></xdr:blipFill></xdr:pic><xdr:clientData/></xdr:twoCellAnchor>
                <xdr:twoCellAnchor><xdr:from><xdr:col>1</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>8</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:from><xdr:to><xdr:col>2</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>8</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:to><xdr:pic><xdr:blipFill><a:blip r:embed="rId1"/></xdr:blipFill></xdr:pic><xdr:clientData/></xdr:twoCellAnchor>
                </xdr:wsDr>""")
            put("xl/drawings/_rels/drawing1.xml.rels", """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="x" Target="../media/image1.jpeg"/><Relationship Id="rId2" Type="x" Target="../media/image2.png"/></Relationships>""")
            z.putNextEntry(ZipEntry("xl/media/image1.jpeg")); z.write(jpeg(1)); z.closeEntry()
            z.putNextEntry(ZipEntry("xl/media/image2.png")); z.write(byteArrayOf(9, 9)); z.closeEntry()
        }
        val reader = XlsxPhotoSheetReader(f)
        assertEquals(listOf("Synthèse", " PHOTOS "), reader.sheetNames())
        val result = reader.read()
        assertEquals(listOf("3", "7b", ""), result.photos.map { it.id })
        assertEquals("Prise le : 03/12/2026", result.photos[0].dateText)
        assertEquals("png", result.photos[1].extension)
        assertEquals(1, result.warnings.size) // ligne 9 sans numéro
    }

    @Test
    fun refusesEncryptedWorkbookAndMissingSheet() {
        val ole = tmp.newFile("chiffre.xlsx")
        ole.writeBytes(byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0, 0))
        try { XlsxPhotoSheetReader(ole).read(); fail() } catch (e: XlsxPhotoSheetReader.UnreadableWorkbookException) { }

        val f = tmp.newFile("x.xlsx")
        f.outputStream().use { XlsxPhotoSheetWriter(it).use { w -> w.addPhoto(XlsxPhotoSheetWriter.Photo("1", jpeg(1), 10, 10, "")) } }
        try {
            XlsxPhotoSheetReader(f).read("Autre"); fail()
        } catch (e: XlsxPhotoSheetReader.SheetNotFoundException) {
            assertEquals(listOf("Photo"), e.sheetNames)
        }
    }

    private fun importVisit(vararg ids: String): VisitFolder {
        val result = XlsxPhotoSheetReader(reportFromWriter(*ids)).read()
        return VisitFolder.createFromImport(tmp.newFolder("FPR"), "Rapport visite.xlsx", result, "14/12/2026")
    }

    private fun VisitFolder.addTag(tag: Int) = add("jpg") { it.writeBytes(jpeg(tag)) }

    @Test
    fun importCreatesVisitFolder() {
        val v = importVisit("1", "2", "4", "5")
        assertEquals("Rapport visite", v.dir.name)
        assertEquals(listOf("1", "2", "4", "5"), v.ids())
        assertEquals(6, v.nextNumber())
        assertEquals(listOf(3), v.gaps())
        val state = v.state()
        assertEquals(Mode.FIXED, state.mode)
        assertEquals(4, state.imported.size)
        val f = v.fileOf("4")!!
        val rec = state.findImported(f.length(), VisitState.crcOf(f))!!
        assertTrue(rec.dateText.contains("02/12/2026"))
    }

    @Test
    fun fixedModeScenarioFromTheSpec() {
        val v = importVisit("1", "2", "3", "4", "5")
        v.delete("3")
        assertEquals("6", v.addTag(60))
        assertEquals(listOf("1", "2", "4", "5", "6"), v.ids())
        // Supprimer la plus grande puis ajouter : le suivant du plus grand présent (règle du 14/12)
        v.delete("6")
        assertEquals("6", v.addTag(70))
        // Le 6 redonné n'est plus proposé au rétablissement
        assertEquals(listOf("3"), v.state().deleted)
        // Un trou au milieu n'est jamais rebouché
        assertEquals(listOf(3), v.gaps())
        assertEquals("7", v.addTag(71))
    }

    @Test
    fun replaceKeepsNumberAndDropsImportedFingerprint() {
        val v = importVisit("1", "2")
        v.replace("2", "jpg") { it.writeBytes(jpeg(99)) }
        assertEquals(listOf("1", "2"), v.ids())
        val f = v.fileOf("2")!!
        assertArrayEquals(jpeg(99), f.readBytes())
        // La nouvelle image n'est plus reconnue comme importée : elle sera datée à l'export
        assertEquals(null, v.state().findImported(f.length(), VisitState.crcOf(f)))
        assertEquals(3, v.nextNumber())
    }

    @Test
    fun restoreGivesBackTheSameNumber() {
        val v = importVisit("1", "2", "3")
        v.delete("2")
        assertEquals(listOf("2"), v.restorable())
        v.restore("2")
        assertEquals(listOf("1", "2", "3"), v.ids())
        assertEquals(emptyList<String>(), v.state().deleted)
    }

    @Test
    fun renumberOnlyInEditMode() {
        val v = importVisit("1", "2")
        try { v.renumber("2", "9"); fail() } catch (e: VisitFolder.RuleException) { }
        v.setMode(Mode.EDIT)
        v.renumber("2", "9")
        try { v.renumber("1", "9"); fail() } catch (e: VisitFolder.RuleException) { }
        v.setMode(Mode.FIXED)
        assertEquals(listOf("1", "9"), v.ids())
        assertEquals(10, v.nextNumber())
        v.setMode(Mode.EDIT)
        v.renumber("9", "2")
        assertEquals(3, v.nextNumber())
        // L'empreinte suit l'image, pas le nom : la photo renumérotée garde sa date d'origine
        val f = v.fileOf("2")!!
        assertTrue(v.state().findImported(f.length(), VisitState.crcOf(f)) != null)
    }

    @Test
    fun stateSurvivesRoundTrip() {
        val s = VisitState("Rap=port\n2.xlsx", "Photo", "14/12/2026", Mode.EDIT, 12, listOf("3", "7"),
            listOf(VisitState.ImportedRecord(10, 20, "Prise le : 01/12/2026; 10:00")))
        assertEquals(s, VisitState.parse(s.serialize()))
    }

    @Test
    fun duplicatesAndMissingNumbersGetDistinctFiles() {
        val result = XlsxPhotoSheetReader(reportFromWriter("1", "1", "")).read()
        val v = VisitFolder.createFromImport(tmp.newFolder("FPR2"), "R.xlsx", result, "")
        assertEquals(listOf("1", "1_doublon2", "SansNumero_L6"), v.ids())
        assertEquals(2, v.nextNumber())
    }

    @Test
    fun plainFolderBecomesVisit() {
        val dir = tmp.newFolder("FPR", "Site neuf")
        File(dir, "1.jpg").writeBytes(jpeg(1))
        File(dir, "4.jpg").writeBytes(jpeg(4))
        val v = VisitFolder.ensure(dir)
        assertEquals(5, v.nextNumber())
        assertEquals("5", v.addTag(5))
        v.delete("1")
        // La photo supprimée part dans une corbeille cachée, invisible dans la liste
        assertEquals(listOf("4", "5"), v.ids())
        assertTrue(File(v.trashDir, ".nomedia").exists())
        assertEquals(listOf("1"), v.restorable())
    }
}

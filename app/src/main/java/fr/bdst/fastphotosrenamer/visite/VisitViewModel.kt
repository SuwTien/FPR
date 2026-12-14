package fr.bdst.fastphotosrenamer.visite

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.bdst.fastphotosrenamer.storage.FolderManager
import fr.bdst.fastphotosrenamer.utils.FilePathUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/**
 * Logique « Reprendre une visite » côté écran : mode EDIT / VS, import d'un rapport,
 * prise de photo numérotée, remplacement, suppression, déplacement en masse numéroté.
 *
 * Les deux modes travaillent dans le même dossier de site, de la même façon :
 * une photo prise ou déplacée reçoit toujours le numéro suivant.
 * EDIT permet en plus le renommage habituel ; VS l'interdit.
 */
class VisitViewModel : ViewModel() {

    // ------------------------------------------------------------ Mode EDIT / VS

    private val _editMode = MutableStateFlow(true)
    val editMode: StateFlow<Boolean> = _editMode

    fun loadSettings(context: Context) {
        _editMode.value = prefs(context).getBoolean(KEY_EDIT_MODE, true)
    }

    fun setEditMode(context: Context, enabled: Boolean) {
        _editMode.value = enabled
        prefs(context).edit().putBoolean(KEY_EDIT_MODE, enabled).apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("fpr_visite", Context.MODE_PRIVATE)

    // ------------------------------------------------------------ Infos du dossier affiché

    /** Ce que le bandeau affiche pour le dossier courant (null = DCIM/Camera, pas un dossier de site). */
    data class FolderInfo(
        val path: String,
        val photoCount: Int,
        val nextNumber: Int,
        val gaps: List<Int>,
        val restorable: List<String>,
        val importedFrom: String?
    )

    private val _folderInfo = MutableStateFlow<FolderInfo?>(null)
    val folderInfo: StateFlow<FolderInfo?> = _folderInfo

    /** Un dossier de site = tout dossier de DCIM/FPR (pas DCIM/Camera). */
    fun isSiteFolder(path: String): Boolean {
        if (path.isEmpty() || FilePathUtils.isCameraFolder(path)) return false
        val app = FilePathUtils.normalizePath(FilePathUtils.getAppFolderPath())
        return FilePathUtils.normalizePath(path).startsWith("$app/") && File(path).isDirectory
    }

    /** Dernier dossier de site ouvert, pour rouvrir l'app dessus. */
    fun lastSiteFolder(context: Context): String? =
        prefs(context).getString(KEY_LAST_FOLDER, null)?.takeIf { isSiteFolder(it) }

    fun rememberFolder(context: Context, path: String) {
        if (isSiteFolder(path)) prefs(context).edit().putString(KEY_LAST_FOLDER, path).apply()
    }

    fun refresh(path: String) {
        viewModelScope.launch {
            _folderInfo.value = withContext(Dispatchers.IO) { readInfo(path) }
        }
    }

    private fun readInfo(path: String): FolderInfo? {
        if (!isSiteFolder(path)) return null
        return try {
            val dir = File(path)
            val visit = VisitFolder(dir)
            val state = VisitState.load(dir)
            if (state == null) {
                // Pas encore de fichier d'état : rien n'est écrit tant qu'on n'agit pas
                val ids = visit.ids()
                FolderInfo(path, ids.size, VisitFolder.maxNumber(ids) + 1, emptyList(), emptyList(), null)
            } else {
                FolderInfo(
                    path = path,
                    photoCount = visit.ids().size,
                    nextNumber = visit.nextNumber(),
                    gaps = visit.gaps(),
                    restorable = visit.restorable(),
                    importedFrom = state.reportName.takeIf { state.imported.isNotEmpty() }
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Lecture du dossier $path", e)
            null
        }
    }

    // ------------------------------------------------------------ Messages et import

    sealed class UiState {
        object Idle : UiState()
        data class Busy(val message: String) : UiState()
        data class ChooseSheet(val reportFile: File, val reportName: String, val sheets: List<String>) : UiState()
        data class FolderExists(val reportFile: File, val reportName: String, val sheet: String?, val existing: File) : UiState()
        data class Imported(val folder: File, val count: Int, val nextNumber: Int, val warnings: List<String>) : UiState()
        data class Message(val title: String, val text: String) : UiState()
    }

    private val _ui = MutableStateFlow<UiState>(UiState.Idle)
    val ui: StateFlow<UiState> = _ui

    fun dismiss() {
        if (_ui.value !is UiState.Busy) _ui.value = UiState.Idle
    }

    private fun error(title: String, e: Throwable) {
        Log.e(TAG, title, e)
        _ui.value = UiState.Message(title, e.message ?: e.javaClass.simpleName)
    }

    /** Étape 1 : copie du rapport choisi, puis lecture de l'onglet Photo. */
    fun importReport(context: Context, uri: Uri, onOpenFolder: (String) -> Unit) {
        val app = context.applicationContext
        _ui.value = UiState.Busy("Lecture du rapport…")
        viewModelScope.launch {
            try {
                val (file, name) = withContext(Dispatchers.IO) { copyToCache(app, uri) }
                continueImport(app, file, name, sheet = null, forceNew = false, onOpenFolder)
            } catch (e: Exception) {
                error("Import impossible", e)
            }
        }
    }

    fun chooseSheet(context: Context, sheet: String, onOpenFolder: (String) -> Unit) {
        val s = _ui.value as? UiState.ChooseSheet ?: return
        viewModelScope.launch { continueImport(context.applicationContext, s.reportFile, s.reportName, sheet, false, onOpenFolder) }
    }

    fun openExisting(onOpenFolder: (String) -> Unit) {
        val s = _ui.value as? UiState.FolderExists ?: return
        _ui.value = UiState.Idle
        onOpenFolder(s.existing.absolutePath)
    }

    fun importAgain(context: Context, onOpenFolder: (String) -> Unit) {
        val s = _ui.value as? UiState.FolderExists ?: return
        viewModelScope.launch { continueImport(context.applicationContext, s.reportFile, s.reportName, s.sheet, true, onOpenFolder) }
    }

    private suspend fun continueImport(
        app: Context, file: File, name: String, sheet: String?, forceNew: Boolean, onOpenFolder: (String) -> Unit
    ) {
        _ui.value = UiState.Busy("Extraction des photos…")
        try {
            val parent = File(FilePathUtils.getAppFolderPath())
            val existing = File(parent, VisitFolder.sanitize(name.substringBeforeLast('.')))
            if (!forceNew && existing.isDirectory && (existing.listFiles()?.isNotEmpty() == true)) {
                _ui.value = UiState.FolderExists(file, name, sheet, existing)
                return
            }
            val result = withContext(Dispatchers.IO) { XlsxPhotoSheetReader(file).read(sheet) }
            val visit = withContext(Dispatchers.IO) {
                parent.mkdirs()
                val now = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE).format(Date())
                VisitFolder.createFromImport(parent, name, result, now) { bytes, _ -> VisitExporter.toJpeg(bytes) }
            }
            withContext(Dispatchers.IO) { file.delete() }
            scanAndWait(app, visit.photoFiles().map { it.absolutePath })
            FolderManager.loadAvailableFolders()
            _ui.value = UiState.Imported(visit.dir, visit.ids().size, visit.nextNumber(), result.warnings)
            onOpenFolder(visit.dir.absolutePath)
        } catch (e: XlsxPhotoSheetReader.SheetNotFoundException) {
            _ui.value = UiState.ChooseSheet(file, name, e.sheetNames)
        } catch (e: Exception) {
            error("Import impossible", e)
        }
    }

    private fun copyToCache(context: Context, uri: Uri): Pair<File, String> {
        var name = "rapport.xlsx"
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.let { name = it }
        }
        val dir = File(context.cacheDir, "import").apply { mkdirs() }
        val target = File(dir, "rapport.xlsx")
        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { input.copyTo(it) }
        } ?: throw IllegalStateException("Fichier illisible")
        return target to name
    }

    // ------------------------------------------------------------ Photos du dossier de site

    /** Fichier temporaire où l'appareil photo enregistre la prochaine prise. */
    fun newCaptureFile(context: Context): File {
        val dir = File(context.cacheDir, "capture").apply { mkdirs() }
        // Ne retirer que les vieux restes : une prise récente peut encore attendre d'être rangée
        val dayAgo = System.currentTimeMillis() - 24L * 3600 * 1000
        dir.listFiles()?.filter { it.lastModified() < dayAgo }?.forEach { it.delete() }
        return File(dir, "prise_${System.currentTimeMillis()}.jpg")
    }

    /**
     * Range une photo prise dans le dossier de site, au numéro suivant
     * (ou à la place de [replaceId] s'il est donné).
     */
    fun storeCapture(context: Context, folderPath: String, capture: File, replaceId: String?, onChanged: () -> Unit) {
        val app = context.applicationContext
        viewModelScope.launch {
            try {
                val target = withContext(Dispatchers.IO) {
                    require(capture.isFile && capture.length() > 0) { "Aucune photo reçue de l'appareil photo" }
                    require(isSiteFolder(folderPath)) { "Aucun dossier de site ouvert pour ranger la photo" }
                    val visit = VisitFolder.ensure(File(folderPath), now())
                    val id = if (replaceId != null) {
                        visit.replace(replaceId, "jpg") { moveFile(capture, it) }
                        replaceId
                    } else {
                        visit.add("jpg") { moveFile(capture, it) }
                    }
                    visit.fileOf(id)
                }
                afterChange(app, folderPath, listOfNotNull(target?.absolutePath), onChanged)
            } catch (e: Exception) {
                error("Photo non enregistrée", e)
            }
        }
    }

    /** Remplace une photo par une image choisie dans la galerie. */
    fun replaceFromUri(context: Context, folderPath: String, id: String, uri: Uri, onChanged: () -> Unit) {
        val app = context.applicationContext
        viewModelScope.launch {
            try {
                val target = withContext(Dispatchers.IO) {
                    val visit = VisitFolder.ensure(File(folderPath), now())
                    visit.replace(id, extensionOf(app, uri)) { copyUri(app, uri, it) }
                    visit.fileOf(id)
                }
                afterChange(app, folderPath, listOfNotNull(target?.absolutePath), onChanged)
            } catch (e: Exception) {
                error("Remplacement impossible", e)
            }
        }
    }

    /** Ajoute des images de la galerie, numérotées à la suite. */
    fun addFromUris(context: Context, folderPath: String, uris: List<Uri>, onChanged: () -> Unit) {
        if (uris.isEmpty()) return
        val app = context.applicationContext
        _ui.value = UiState.Busy("Ajout des photos…")
        viewModelScope.launch {
            try {
                val paths = withContext(Dispatchers.IO) {
                    val visit = VisitFolder.ensure(File(folderPath), now())
                    uris.mapNotNull { uri ->
                        val id = visit.add(extensionOf(app, uri)) { copyUri(app, uri, it) }
                        visit.fileOf(id)?.absolutePath
                    }
                }
                _ui.value = UiState.Idle
                afterChange(app, folderPath, paths, onChanged)
            } catch (e: Exception) {
                error("Ajout impossible", e)
            }
        }
    }

    fun delete(context: Context, folderPath: String, id: String, onChanged: () -> Unit) {
        val app = context.applicationContext
        viewModelScope.launch {
            try {
                val old = withContext(Dispatchers.IO) {
                    val visit = VisitFolder.ensure(File(folderPath), now())
                    val f = visit.fileOf(id)?.absolutePath
                    visit.delete(id)
                    f
                }
                afterChange(app, folderPath, listOfNotNull(old), onChanged)
            } catch (e: Exception) {
                error("Suppression impossible", e)
            }
        }
    }

    fun restore(context: Context, folderPath: String, id: String, onChanged: () -> Unit) {
        val app = context.applicationContext
        viewModelScope.launch {
            try {
                val f = withContext(Dispatchers.IO) {
                    val visit = VisitFolder.ensure(File(folderPath), now())
                    visit.restore(id)
                    visit.fileOf(id)?.absolutePath
                }
                afterChange(app, folderPath, listOfNotNull(f), onChanged)
            } catch (e: Exception) {
                error("Restauration impossible", e)
            }
        }
    }

    /**
     * Déplacement en masse vers un dossier de site : les photos sont numérotées à la suite,
     * dans l'ordre de prise de vue (date du fichier).
     */
    fun moveNumbered(context: Context, sourcePath: String, destPath: String, onChanged: () -> Unit) {
        val app = context.applicationContext
        _ui.value = UiState.Busy("Déplacement des photos…")
        viewModelScope.launch {
            try {
                val (paths, count) = withContext(Dispatchers.IO) {
                    val source = File(sourcePath)
                    val files = (source.listFiles() ?: emptyArray())
                        .filter { it.isFile && it.length() > 0 && FilePathUtils.isImageFile(it.name) && !FilePathUtils.isTrashFile(it.name) }
                        .sortedBy { it.lastModified() }
                    val visit = VisitFolder.ensure(File(destPath), now())
                    val touched = mutableListOf<String>()
                    var moved = 0
                    for (f in files) {
                        val id = visit.add(f.extension) { moveFile(f, it) }
                        touched += f.absolutePath
                        visit.fileOf(id)?.let { touched += it.absolutePath }
                        moved++
                    }
                    touched to moved
                }
                _ui.value = if (count == 0) UiState.Message("Déplacement", "Aucune photo à déplacer.")
                else UiState.Message("Déplacement", "$count photo(s) déplacée(s) et numérotée(s).")
                afterChange(app, destPath, paths, onChanged)
            } catch (e: Exception) {
                error("Déplacement impossible", e)
            }
        }
    }

    /** Crée un dossier de site dans DCIM/FPR (première visite). */
    fun createSiteFolder(name: String): File? {
        val clean = VisitFolder.sanitize(name)
        if (clean.isEmpty()) return null
        val dir = File(FilePathUtils.getAppFolderPath(), clean)
        if (!dir.isDirectory && !dir.mkdirs()) return null
        VisitFolder.ensure(dir, now())
        return dir
    }

    // ------------------------------------------------------------ Interne

    private suspend fun afterChange(app: Context, folderPath: String, paths: List<String>, onChanged: () -> Unit) {
        scanAndWait(app, paths)
        _folderInfo.value = withContext(Dispatchers.IO) { readInfo(folderPath) }
        onChanged()
    }

    /** Met à jour la galerie Android pour ces fichiers et attend la fin (les fichiers absents en sont retirés). */
    private suspend fun scanAndWait(context: Context, paths: List<String>) {
        if (paths.isEmpty()) return
        withTimeoutOrNull(15_000) { suspendCancellableCoroutine { cont ->
            val left = AtomicInteger(paths.size)
            MediaScannerConnection.scanFile(context, paths.toTypedArray(), null) { _, _ ->
                if (left.decrementAndGet() == 0 && cont.isActive) cont.resume(Unit)
            }
        } }
    }

    private fun moveFile(from: File, to: File) {
        if (!from.renameTo(to)) {
            from.copyTo(to, overwrite = true)
            from.delete()
        }
    }

    private fun copyUri(context: Context, uri: Uri, to: File) {
        context.contentResolver.openInputStream(uri)?.use { input ->
            to.outputStream().use { input.copyTo(it) }
        } ?: throw IllegalStateException("Image illisible")
    }

    private fun extensionOf(context: Context, uri: Uri): String {
        val type = context.contentResolver.getType(uri)
        return type?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) } ?: "jpg"
    }

    private fun now() = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE).format(Date())

    companion object {
        private const val TAG = "VisitViewModel"
        private const val KEY_EDIT_MODE = "mode_edition"
        private const val KEY_LAST_FOLDER = "dernier_dossier"
    }
}

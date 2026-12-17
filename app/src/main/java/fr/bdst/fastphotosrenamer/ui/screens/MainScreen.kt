package fr.bdst.fastphotosrenamer.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.bdst.fastphotosrenamer.export.ExportDialogs
import fr.bdst.fastphotosrenamer.viewmodel.PhotosViewModel
import fr.bdst.fastphotosrenamer.ui.components.FolderPickerDialog
import fr.bdst.fastphotosrenamer.ui.components.CreateFolderDialog
import fr.bdst.fastphotosrenamer.ui.components.AboutMenuButton
import fr.bdst.fastphotosrenamer.ui.components.FunctionalityDialog
import fr.bdst.fastphotosrenamer.ui.components.LicenseDialog
import fr.bdst.fastphotosrenamer.ui.components.CreditsDialog
import fr.bdst.fastphotosrenamer.ui.components.FullLicenseDialog
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedButton

import android.Manifest
import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import fr.bdst.fastphotosrenamer.model.PhotoModel
import fr.bdst.fastphotosrenamer.visite.RestoreDialog
import fr.bdst.fastphotosrenamer.visite.SiteNameDialog
import fr.bdst.fastphotosrenamer.visite.VisitBanner
import fr.bdst.fastphotosrenamer.visite.VisitDialogs
import fr.bdst.fastphotosrenamer.visite.VisitPhotoDialog
import fr.bdst.fastphotosrenamer.visite.VisitViewModel
import java.io.File

private const val XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: PhotosViewModel,
    visitViewModel: VisitViewModel,
    onCameraClick: () -> Unit = {}
) {
    val photos by viewModel.photos.collectAsStateWithLifecycle(initialValue = emptyList())
    val selectedPhoto by viewModel.selectedPhoto.collectAsStateWithLifecycle(initialValue = null)
    val currentFolder by viewModel.currentFolder.collectAsStateWithLifecycle()
    val availableFolders by viewModel.availableFolders.collectAsStateWithLifecycle(initialValue = emptyList())
    val shouldOpenFolderDropdown by viewModel.shouldOpenFolderDropdown.collectAsStateWithLifecycle(initialValue = false)
    
    // États pour le chargement paginé
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle(initialValue = false)
    val isLoadingMore by viewModel.isLoadingMore.collectAsStateWithLifecycle(initialValue = false)
    val hasMorePhotos by viewModel.hasMorePhotos.collectAsStateWithLifecycle(initialValue = false)
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()
    
    // Nouveaux états pour le mode plein écran
    val fullscreenMode by viewModel.fullscreenMode.collectAsStateWithLifecycle(initialValue = false)
    val fullscreenPhotoIndex by viewModel.fullscreenPhotoIndex.collectAsStateWithLifecycle(initialValue = 0)
    
    val context = LocalContext.current

    // ---------------------------------------------------------------- Visites (modes EDIT / VS)
    val editMode by visitViewModel.editMode.collectAsStateWithLifecycle()
    val folderInfo by visitViewModel.folderInfo.collectAsStateWithLifecycle()
    val visitUi by visitViewModel.ui.collectAsStateWithLifecycle()
    var visitPhotoId by remember { mutableStateOf<String?>(null) }
    var visitPhoto by remember { mutableStateOf<PhotoModel?>(null) } // photo touchée (pour Renommer)
    var siteDialogThenCamera by remember { mutableStateOf<Boolean?>(null) } // null = fermé
    var showRestoreDialog by remember { mutableStateOf(false) }
    var pendingCapturePath by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingReplaceId by rememberSaveable { mutableStateOf<String?>(null) }
    // Dossier de destination de la prise en cours : gardé même si Android ferme l'app
    // pendant que l'appareil photo est ouvert (manque de mémoire)
    var pendingCaptureFolder by rememberSaveable { mutableStateOf<String?>(null) }
    var relaunchCamera by remember { mutableStateOf(false) }

    val reloadVisit: () -> Unit = {
        viewModel.loadPhotos(context)
        visitViewModel.refresh(viewModel.currentFolder.value)
    }
    val openFolder: (String) -> Unit = { path ->
        viewModel.setCurrentFolder(path)
        viewModel.loadAvailableFolders(context)
        visitViewModel.rememberFolder(context, path)
    }

    // Appareil photo : chaque prise est rangée tout de suite au numéro suivant, puis l'appareil se rouvre
    val takePictureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val file = pendingCapturePath?.let { File(it) }
        val replaceId = pendingReplaceId
        val folder = pendingCaptureFolder ?: viewModel.currentFolder.value
        pendingCapturePath = null
        pendingReplaceId = null
        pendingCaptureFolder = null
        // Certains appareils photo renvoient « échec » alors que l'image est bien écrite
        val gotImage = file != null && file.isFile && file.length() > 0
        if (ok || gotImage) {
            if (file != null) {
                // Après une fermeture de l'app par Android, on revient sur le bon dossier
                if (viewModel.currentFolder.value != folder) openFolder(folder)
                visitViewModel.storeCapture(context, folder, file, replaceId) {
                    reloadVisit()
                    if (replaceId == null) relaunchCamera = true
                }
            }
        }
    }

    fun launchCaptureNow() {
        val file = visitViewModel.newCaptureFile(context)
        pendingCapturePath = file.absolutePath
        pendingCaptureFolder = viewModel.currentFolder.value
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        try {
            takePictureLauncher.launch(uri)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, "Aucune application d'appareil photo trouvée", Toast.LENGTH_SHORT).show()
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCaptureNow()
        else Toast.makeText(context, "L'appareil photo n'est pas autorisé", Toast.LENGTH_SHORT).show()
    }

    fun launchCapture(replaceId: String?) {
        pendingReplaceId = replaceId
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            launchCaptureNow()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    LaunchedEffect(relaunchCamera) {
        if (relaunchCamera) {
            relaunchCamera = false
            launchCapture(null)
        }
    }

    val galleryReplaceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val id = pendingReplaceId
        pendingReplaceId = null
        if (uri != null && id != null) {
            visitViewModel.replaceFromUri(context, viewModel.currentFolder.value, id, uri, reloadVisit)
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) visitViewModel.importReport(context, uri, openFolder)
    }

    /** Bouton photo : dans un dossier de site, prise numérotée ; sinon, on crée d'abord le site. */
    val onPhotoButton: () -> Unit = {
        if (visitViewModel.isSiteFolder(viewModel.currentFolder.value)) launchCapture(null)
        else siteDialogThenCamera = true
    }

    /**
     * Toucher une photo : dans un dossier de site, fenêtre « Photo N » (Remplacer / Supprimer,
     * + Renommer en EDIT) ; hors dossier de site, renommage direct en EDIT.
     */
    val onPhotoTap: (PhotoModel) -> Unit = { photo ->
        when {
            visitViewModel.isSiteFolder(viewModel.currentFolder.value) -> {
                visitPhoto = photo
                visitPhotoId = photo.file.nameWithoutExtension
            }
            editMode -> viewModel.selectPhoto(photo)
            else -> Toast.makeText(context, "Mode VS : renommage désactivé (case « Mode édition » du menu)", Toast.LENGTH_SHORT).show()
        }
    }
    
    var showImages by remember { mutableStateOf(true) }
    var showFolderPicker by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    
    // Nouveaux états pour le menu "À propos"
    var showAboutMenu by remember { mutableStateOf(false) }
    var showFunctionalityDialog by remember { mutableStateOf(false) }
    var showLicenseDialog by remember { mutableStateOf(false) }
    var showCreditsDialog by remember { mutableStateOf(false) }
    var showFullLicenseDialog by remember { mutableStateOf(false) } // Nouvel état pour la licence complète
    
    // Effet pour charger les photos une seule fois au démarrage
    LaunchedEffect(Unit) {
        visitViewModel.loadSettings(context)
        viewModel.loadAvailableFolders(context)
        // Rouvrir le dernier dossier de site utilisé
        val last = visitViewModel.lastSiteFolder(context)
        if (last != null && viewModel.currentFolder.value != last) {
            viewModel.setCurrentFolder(last)
        } else {
            viewModel.loadPhotosFromFolder(context, viewModel.currentFolder.value)
        }
    }
    
    // Effet pour recharger les photos quand le dossier change
    LaunchedEffect(currentFolder) {
        // Recharger les photos du nouveau dossier
        viewModel.loadPhotosFromFolder(context, currentFolder)
        visitViewModel.refresh(currentFolder)
        visitViewModel.rememberFolder(context, currentFolder)
        
        // Sécurité supplémentaire : si une photo était sélectionnée, vérifier si elle est toujours valide
        // dans le nouveau répertoire, sinon effacer la sélection
        val currentSelectedPhoto = selectedPhoto // Capture locale de la valeur
        if (currentSelectedPhoto != null) {
            val photoIndex = viewModel.getPhotoIndex(currentSelectedPhoto)
            if (photoIndex == -1) {
                // La photo sélectionnée n'existe pas dans le nouveau répertoire
                viewModel.clearSelectedPhoto()
            }
        }
    }
    
    // Effet pour ouvrir automatiquement le menu déroulant après la création d'un dossier
    LaunchedEffect(shouldOpenFolderDropdown) {
        if (shouldOpenFolderDropdown) {
            showFolderPicker = true
            // Réinitialiser l'état après avoir ouvert le menu
            viewModel.resetShouldOpenFolderDropdown()
        }
    }
    
    // Mode plein écran prioritaire sur tout le reste
    if (fullscreenMode && photos.isNotEmpty()) {
        PhotoFullscreenScreen(
            photos = photos,
            initialPhotoIndex = fullscreenPhotoIndex,
            onBack = { 
                // Correction du retour : désactiver le mode plein écran sans sélectionner de photo
                viewModel.setFullscreenMode(false) 
                // Garantir qu'aucune photo n'est sélectionnée pour revenir à la grille
                viewModel.clearSelectedPhoto()
            },
            onRename = { photo, ctx ->
                if (!editMode || visitViewModel.isSiteFolder(viewModel.currentFolder.value)) {
                    // Dossier de site (ou mode VS) : fenêtre « Photo N »
                    onPhotoTap(photo)
                    return@PhotoFullscreenScreen
                }
                // Sauvegarder l'état du mode plein écran et l'index actuel
                val currentIndex = viewModel.fullscreenPhotoIndex.value
                // Indiquer qu'on vient du mode plein écran pour pouvoir y revenir
                viewModel.setWasInFullscreenMode(true)
                // Temporairement désactiver le mode plein écran pour renommer
                viewModel.setFullscreenMode(false)
                viewModel.selectPhoto(photo)
            },
            onLaunchCamera = onPhotoButton,
            viewModel = viewModel
        )
    }
    // Mode détail d'une photo sélectionnée
    else if (selectedPhoto != null) {
        // Utiliser la nouvelle approche par index au lieu de la référence directe
        val photoIndex = viewModel.getPhotoIndex(selectedPhoto!!)
        
        // Vérifier que l'index est valide avant de continuer
        if (photoIndex != -1 && photos.isNotEmpty()) {
            PhotoDetailScreen(
                // Passage de la liste complète des photos et l'index
                photos = photos,
                photoIndex = photoIndex,
                onBack = { 
                    // Si on vient du mode plein écran, y retourner après renommage
                    if (viewModel.wasInFullscreenMode) {
                        viewModel.clearSelectedPhoto()
                        viewModel.setFullscreenMode(true)
                        viewModel.resetWasInFullscreenMode()
                    } else {
                        // Comportement normal : retour à la grille
                        viewModel.clearSelectedPhoto()
                    }
                },
                onRename = { photo, newName, ctx ->
                    val result = viewModel.renamePhoto(ctx, photo, newName)
                    // Si on vient du mode plein écran, retourner en mode plein écran après le renommage
                    if (viewModel.wasInFullscreenMode) {
                        viewModel.clearSelectedPhoto()
                        viewModel.setFullscreenMode(true)
                        viewModel.resetWasInFullscreenMode()
                    }
                    result
                },
                onDelete = { photo, ctx ->
                    val result = viewModel.deletePhoto(ctx, photo)
                    viewModel.clearSelectedPhoto()
                    result
                },
                viewModel = viewModel,
                startInRenamingMode = true // Activer le mode renommage direct
            )
        } else {
            // Si l'index est invalide, revenir à la grille
            viewModel.clearSelectedPhoto()
        }
    } 
    // Mode grille normal
    else {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        // Box avec padding horizontal uniforme
                        Box(modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 0.dp, end = 16.dp)  // 0 à gauche, x3 à droite
                        ) {
                            ElevatedButton(
                                onClick = { showFolderPicker = true },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.elevatedButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center, // Centrer le contenu
                                    modifier = Modifier.fillMaxWidth() // Sans padding asymétrique
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Settings,
                                        contentDescription = "Paramètres dossier",
                                        modifier = Modifier.padding(end = 8.dp)
                                    )
                                    
                                    Text(
                                        text = currentFolder.split("/").lastOrNull() ?: "DCIM",
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    
                                    Icon(
                                        imageVector = Icons.Default.ArrowDropDown,
                                        contentDescription = null,
                                        modifier = Modifier.padding(start = 8.dp)
                                    )
                                }
                            }
                        }
                    },
                    actions = {
                        // Bouton avec les trois points pour le menu "À propos"
                        AboutMenuButton(
                            showAboutMenu = showAboutMenu,
                            onShowAboutMenuChange = { showAboutMenu = it },
                            onShowFunctionalityDialog = { showFunctionalityDialog = true },
                            onShowLicenseDialog = { showLicenseDialog = true },
                            onShowCreditsDialog = { showCreditsDialog = true },
                            onExportClick = { viewModel.exportToExcel(context) },
                            onNewVisitClick = { siteDialogThenCamera = false },
                            onImportClick = {
                                try {
                                    importLauncher.launch(arrayOf(XLSX_MIME, "application/octet-stream"))
                                } catch (e: ActivityNotFoundException) {
                                    Toast.makeText(context, "Aucun sélecteur de fichiers disponible", Toast.LENGTH_SHORT).show()
                                }
                            },
                            editMode = editMode,
                            onEditModeChange = { visitViewModel.setEditMode(context, it) }
                        )
                    }
                )
            },
            bottomBar = {
                BottomAppBar(
                    containerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp),
                    content = { 
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            FloatingActionButton(
                                onClick = onPhotoButton,
                                containerColor = MaterialTheme.colorScheme.primary
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Camera,
                                    contentDescription = "Prendre une photo",
                                )
                            }
                        }
                    }
                )
            }
        ) { paddingValues ->
          Column(modifier = Modifier.padding(paddingValues)) {
            VisitBanner(
                editMode = editMode,
                info = folderInfo,
                onRestoreClick = { showRestoreDialog = true }
            )
            PhotoGridScreen(
                photos = photos,
                onPhotoClick = onPhotoTap,
                onPhotoZoom = { photo ->
                    // Activer le mode plein écran avec l'index de la photo
                    val index = viewModel.getPhotoIndex(photo)
                    if (index != -1) {
                        viewModel.setFullscreenPhotoIndex(index)
                        viewModel.setFullscreenMode(true)
                    }
                },
                showImages = showImages,
                isLoading = isLoading,
                isLoadingMore = isLoadingMore,
                hasMorePhotos = hasMorePhotos,
                onLoadMore = { viewModel.loadMorePhotos(context) },
                modifier = Modifier.weight(1f)
            )
          }
        }
    }
    
    // Dialogue de sélection de dossier
    if (showFolderPicker) {
        FolderPickerDialog(
            currentFolder = currentFolder,
            availableFolders = availableFolders,
            onFolderSelected = { folder -> 
                viewModel.setCurrentFolder(folder)
                showFolderPicker = false
            },
            onMovePhotos = { sourceFolder, destFolder ->
                if (visitViewModel.isSiteFolder(destFolder)) {
                    // Vers un dossier de site : photos numérotées à la suite (EDIT comme VS)
                    visitViewModel.moveNumbered(context, sourceFolder, destFolder, reloadVisit)
                } else {
                    viewModel.movePhotosFromCamera(context, sourceFolder, destFolder)
                }
                showFolderPicker = false
            },
            onCreateFolder = {
                showFolderPicker = false
                showCreateFolderDialog = true
            },
            onDismiss = { showFolderPicker = false }
        )
    }               
    
    // Dialogue de création de dossier
    if (showCreateFolderDialog) {
        CreateFolderDialog(
            onDismiss = { showCreateFolderDialog = false },
            onConfirm = { folderName -> 
                viewModel.createNewFolder(context, folderName)
                showCreateFolderDialog = false
            }
        )
    }
    
    // Dialogues du menu "À propos"
    
    // Dialogue Fonctionnement
    if (showFunctionalityDialog) {
        FunctionalityDialog(
            onDismiss = { showFunctionalityDialog = false }
        )
    }
    
    // Dialogue Licence
    if (showLicenseDialog) {
        LicenseDialog(
            onDismiss = { showLicenseDialog = false },
            onShowFullLicense = { 
                showLicenseDialog = false  // Fermer le dialogue de licence standard
                showFullLicenseDialog = true  // Ouvrir le dialogue de licence complète
            }
        )
    }
    
    // Dialogue de licence complète
    if (showFullLicenseDialog) {
        FullLicenseDialog(
            onDismiss = { showFullLicenseDialog = false }
        )
    }
    
    // Dialogue Crédits
    if (showCreditsDialog) {
        CreditsDialog(
            onDismiss = { showCreditsDialog = false }
        )
    }

    // ---------------------------------------------------------------- Dialogues des visites
    visitPhotoId?.let { id ->
        VisitPhotoDialog(
            id = id,
            onReplaceCamera = { visitPhotoId = null; launchCapture(id) },
            onReplaceGallery = {
                visitPhotoId = null
                pendingReplaceId = id
                galleryReplaceLauncher.launch("image/*")
            },
            onDelete = {
                visitPhotoId = null
                viewModel.setFullscreenMode(false)
                visitViewModel.delete(context, viewModel.currentFolder.value, id, reloadVisit)
            },
            onDismiss = { visitPhotoId = null },
            onRename = if (!editMode) null else ({
                visitPhotoId = null
                visitPhoto?.let { photo ->
                    if (viewModel.fullscreenMode.value) {
                        // Revenir au plein écran après le renommage
                        viewModel.setWasInFullscreenMode(true)
                        viewModel.setFullscreenMode(false)
                    }
                    viewModel.selectPhoto(photo)
                }
            })
        )
    }

    siteDialogThenCamera?.let { thenCamera ->
        SiteNameDialog(
            confirmLabel = if (thenCamera) "Créer et prendre la photo" else "Créer la visite",
            onConfirm = { name ->
                siteDialogThenCamera = null
                val dir = visitViewModel.createSiteFolder(name)
                if (dir == null) {
                    Toast.makeText(context, "Impossible de créer ce dossier", Toast.LENGTH_SHORT).show()
                } else {
                    openFolder(dir.absolutePath)
                    if (thenCamera) launchCapture(null)
                }
            },
            onDismiss = { siteDialogThenCamera = null }
        )
    }

    if (showRestoreDialog) {
        RestoreDialog(
            ids = folderInfo?.restorable ?: emptyList(),
            onRestore = { id ->
                showRestoreDialog = false
                visitViewModel.restore(context, viewModel.currentFolder.value, id, reloadVisit)
            },
            onDismiss = { showRestoreDialog = false }
        )
    }

    VisitDialogs(
        state = visitUi,
        onChooseSheet = { sheet -> visitViewModel.chooseSheet(context, sheet, openFolder) },
        onOpenExisting = { visitViewModel.openExisting(openFolder) },
        onImportAgain = { visitViewModel.importAgain(context, openFolder) },
        onDismiss = { visitViewModel.dismiss() }
    )

    // Avancement et résultat de l'export Excel
    ExportDialogs(
        state = exportState,
        onDismiss = { viewModel.dismissExportState() }
    )
}
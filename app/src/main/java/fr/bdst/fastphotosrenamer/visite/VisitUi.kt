package fr.bdst.fastphotosrenamer.visite

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import fr.bdst.fastphotosrenamer.visite.VisitViewModel.FolderInfo
import fr.bdst.fastphotosrenamer.visite.VisitViewModel.UiState

/**
 * Bandeau au-dessus des photos : « EDIT » ou « VS », puis l'état du dossier de site.
 * Toucher le bandeau ouvre la liste des photos supprimées (quand il y en a).
 */
@Composable
fun VisitBanner(editMode: Boolean, info: FolderInfo?, onRestoreClick: () -> Unit, modifier: Modifier = Modifier) {
    val color = if (editMode) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.primaryContainer
    val onColor = if (editMode) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onPrimaryContainer
    val detail = when {
        info == null -> "Photo : choisis ou crée un dossier de site"
        else -> buildString {
            append("${info.photoCount} photo(s) · prochain n° ${info.nextNumber}")
            if (info.gaps.isNotEmpty()) append(" · trous : ${info.gaps.joinToString(", ")}")
        }
    }
    Surface(color = color, contentColor = onColor, modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clickable(enabled = info?.restorable?.isNotEmpty() == true, onClick = onRestoreClick)
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                text = if (editMode) "EDIT" else "VS",
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(detail, style = MaterialTheme.typography.bodySmall)
                info?.importedFrom?.let {
                    Text("Repris de : $it", style = MaterialTheme.typography.bodySmall, maxLines = 1)
                }
                if (info?.restorable?.isNotEmpty() == true) {
                    Text("Supprimées : ${info.restorable.joinToString(", ")} (toucher pour rétablir)",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

/**
 * Fenêtre d'une photo (toucher une vignette) : « Photo N », Remplacer (Photo / Galerie),
 * Renommer (mode édition seulement) et Supprimer. Le numéro ne change pas en remplaçant.
 */
@Composable
fun VisitPhotoDialog(
    id: String,
    onReplaceCamera: () -> Unit,
    onReplaceGallery: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    onRename: (() -> Unit)? = null
) {
    val danger = Color(0xFFD32F2F)
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Supprimer la photo $id ?") },
            text = { Text("Rétablissable depuis le bandeau.") },
            confirmButton = { TextButton(onClick = onDelete) { Text("Supprimer", color = danger) } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } }
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Photo $id") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Remplacer", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onReplaceCamera, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Photo")
                    }
                    OutlinedButton(onClick = onReplaceGallery, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Galerie")
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (onRename != null) {
                    OutlinedButton(onClick = onRename, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Renommer")
                    }
                }
                Button(
                    onClick = { confirmDelete = true },
                    colors = ButtonDefaults.buttonColors(containerColor = danger, contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Supprimer")
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer") } }
    )
}

/** Première photo depuis DCIM/Camera : nom du site, puis création du dossier. */
@Composable
fun SiteNameDialog(confirmLabel: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nouveau site") },
        text = {
            Column {
                Text("Les photos de la visite sont rangées et numérotées dans un dossier de site (DCIM/FPR). Nom du site :")
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } }
    )
}

@Composable
fun RestoreDialog(ids: List<String>, onRestore: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Photos supprimées") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Une photo rétablie reprend son propre numéro.", style = MaterialTheme.typography.bodySmall)
                ids.forEach { id -> TextButton(onClick = { onRestore(id) }) { Text("Rétablir la photo $id") } }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer") } }
    )
}

/** Avancement, choix et résultats de l'import d'un rapport. */
@Composable
fun VisitDialogs(
    state: UiState,
    onChooseSheet: (String) -> Unit,
    onOpenExisting: () -> Unit,
    onImportAgain: () -> Unit,
    onDismiss: () -> Unit
) {
    when (state) {
        is UiState.Idle -> Unit

        is UiState.Busy -> AlertDialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            title = { Text("Patiente…") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator()
                    Spacer(Modifier.width(16.dp))
                    Text(state.message)
                }
            },
            confirmButton = {}
        )

        is UiState.ChooseSheet -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Onglet « Photo » introuvable") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Choisis l'onglet qui contient les photos :")
                    state.sheets.forEach { s -> TextButton(onClick = { onChooseSheet(s) }) { Text(s) } }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text("Annuler") } }
        )

        is UiState.FolderExists -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Ce site existe déjà") },
            text = { Text("Le dossier « ${state.existing.name} » existe déjà sur le téléphone. Reprendre ce dossier, ou importer à nouveau le rapport dans un nouveau dossier ?") },
            confirmButton = { TextButton(onClick = onOpenExisting) { Text("Reprendre le dossier") } },
            dismissButton = { TextButton(onClick = onImportAgain) { Text("Importer à nouveau") } }
        )

        is UiState.Imported -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Visite reprise") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("${state.count} photo(s) reprise(s) dans « ${state.folder.name} ». Prochain numéro : ${state.nextNumber}.")
                    if (state.warnings.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("À vérifier :", fontWeight = FontWeight.Bold)
                        state.warnings.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } }
        )

        is UiState.Message -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(state.title) },
            text = { Text(state.text) },
            confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } }
        )
    }
}

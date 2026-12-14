package fr.bdst.fastphotosrenamer.export

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import fr.bdst.fastphotosrenamer.viewmodel.PhotosViewModel.ExportState
import java.io.File

private const val XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

/** Affiche l'avancement puis le résultat de l'export Excel. */
@Composable
fun ExportDialogs(state: ExportState, onDismiss: () -> Unit) {
    val context = LocalContext.current
    when (state) {
        is ExportState.Idle -> Unit

        is ExportState.InProgress -> AlertDialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            title = { Text("Export Excel") },
            text = {
                Column {
                    if (state.total == 0) {
                        Text("Préparation…")
                        Spacer(Modifier.height(12.dp))
                        CircularProgressIndicator()
                    } else {
                        Text("Photo ${state.done} sur ${state.total}")
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(
                            progress = { state.done.toFloat() / state.total },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {}
        )

        is ExportState.Success -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Fichier Excel créé") },
            text = {
                Text("${state.photoCount} photo(s) exportée(s) dans :\n${state.file.parentFile?.name}/${state.file.name}")
            },
            confirmButton = {
                TextButton(onClick = { openFile(context, state.file); onDismiss() }) { Text("Ouvrir") }
            },
            dismissButton = {
                TextButton(onClick = { shareFile(context, state.file); onDismiss() }) { Text("Partager") }
            }
        )

        is ExportState.Error -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Export impossible") },
            text = { Text(state.message) },
            confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } }
        )
    }
}

private fun uriFor(context: Context, file: File) =
    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

private fun openFile(context: Context, file: File) {
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uriFor(context, file), XLSX_MIME)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "Aucune application pour ouvrir un fichier Excel", Toast.LENGTH_LONG).show()
    }
}

private fun shareFile(context: Context, file: File) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = XLSX_MIME
        putExtra(Intent.EXTRA_STREAM, uriFor(context, file))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Partager le fichier Excel").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

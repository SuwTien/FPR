package fr.bdst.fastphotosrenamer.utils

import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import java.io.File

/**
 * Classe utilitaire pour scanner les fichiers médias de manière compatible avec toutes les versions Android
 */
object MediaScannerHelper {
    
    /**
     * Scanne un fichier pour le rendre visible dans la galerie système
     * Compatible Android 8+ (API 26+)
     * 
     * @param context Le contexte de l'application
     * @param file Le fichier à scanner
     */
    fun scanFile(context: Context, file: File) {
        if (!file.exists()) return
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Android 10+ : Utiliser MediaScannerConnection (recommandé)
            MediaScannerConnection.scanFile(
                context,
                arrayOf(file.absolutePath),
                null
            ) { path, uri ->
                // Callback optionnel pour debug
                android.util.Log.d("MediaScanner", "Scanné: $path -> $uri")
            }
        } else {
            // Android 8-9 : Fallback sur le broadcast (toujours supporté)
            @Suppress("DEPRECATION")
            val intent = Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE)
            intent.data = Uri.fromFile(file)
            context.sendBroadcast(intent)
        }
    }
    
    /**
     * Scanne plusieurs fichiers en une seule opération
     * 
     * @param context Le contexte de l'application
     * @param files Liste des fichiers à scanner
     */
    fun scanFiles(context: Context, files: List<File>) {
        val existingFiles = files.filter { it.exists() }
        if (existingFiles.isEmpty()) return
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Android 10+ : Scanner tous les fichiers en batch
            MediaScannerConnection.scanFile(
                context,
                existingFiles.map { it.absolutePath }.toTypedArray(),
                null,
                null
            )
        } else {
            // Android 8-9 : Scanner individuellement
            existingFiles.forEach { file ->
                @Suppress("DEPRECATION")
                val intent = Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE)
                intent.data = Uri.fromFile(file)
                context.sendBroadcast(intent)
            }
        }
    }
}

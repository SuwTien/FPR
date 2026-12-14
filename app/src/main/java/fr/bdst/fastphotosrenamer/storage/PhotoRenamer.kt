package fr.bdst.fastphotosrenamer.storage

import android.Manifest
import android.app.Activity
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import fr.bdst.fastphotosrenamer.model.PhotoModel
import fr.bdst.fastphotosrenamer.utils.MediaScannerHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

object PhotoRenamer {
    
    // Interface pour les callbacks après renommage
    interface RenameCallback {
        fun onRenameSuccess(newName: String)
        fun onRenameInProgress(inProgress: Boolean)
        fun onRenameComplete(reloadPhotos: Boolean)
    }
    
    /**
     * Méthode principale pour renommer une photo
     */
    fun renamePhoto(context: Context, photo: PhotoModel, newName: String, callback: RenameCallback): Boolean {
        callback.onRenameInProgress(true)
        
        try {
            // Vérifier les permissions
            if (!checkPermissions(context)) {
                callback.onRenameInProgress(false)
                return false
            }
            
            val contentResolver: ContentResolver = context.contentResolver
            
            // Détection du type de stockage
            val isOnSDCard = photo.file.absolutePath.startsWith("/storage/") && 
                            !photo.file.absolutePath.startsWith("/storage/emulated/0")
            
            // NOUVELLE PARTIE: Bloquer le renommage sur carte SD avec message explicatif
            if (isOnSDCard) {
                Toast.makeText(
                    context, 
                    "Le renommage sur carte SD n'est pas pris en charge dans cette version. " +
                    "Veuillez utiliser le stockage interne.",
                    Toast.LENGTH_LONG
                ).show()
                callback.onRenameInProgress(false)
                return false
            }
            
            // Si c'est sur le stockage interne, procéder au renommage normal
            return renameOnInternalStorage(context, photo, newName, contentResolver, callback)
            
        } catch (e: Exception) {
            Toast.makeText(context, "Exception: ${e.message}", Toast.LENGTH_SHORT).show()
            e.printStackTrace()
            
            // Vérifier si le renommage a quand même réussi
            val newFile = File(photo.file.parent, newName)
            if (newFile.exists()) {
                callback.onRenameSuccess(newName)
                callback.onRenameComplete(true)
                return true
            }
            
            callback.onRenameInProgress(false)
            return false
        } finally {
            // Toujours désactiver l'indicateur de progression
            callback.onRenameInProgress(false)
        }
    }
    
    /**
     * Vérifier les permissions nécessaires selon la version d'Android
     */
    private fun checkPermissions(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager()) {
                Toast.makeText(context, "L'accès à tous les fichiers est nécessaire pour renommer", Toast.LENGTH_LONG).show()
                
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                val uri = Uri.fromParts("package", context.packageName, null)
                intent.data = uri
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                
                context.startActivity(intent)
                return false
            }
        }
        // Pour Android 8-10, les permissions WRITE_EXTERNAL_STORAGE suffisent (déjà dans le Manifest)
        
        return true
    }
    
    /**
     * Méthodes pour le renommage sur stockage interne
     */
    private fun renameOnInternalStorage(
        context: Context,
        photo: PhotoModel,
        newName: String,
        contentResolver: ContentResolver,
        callback: RenameCallback
    ): Boolean {
        val oldFile = photo.file
        
        // Vérifier que le fichier existe
        if (!oldFile.exists()) {
            Toast.makeText(context, "Fichier introuvable", Toast.LENGTH_SHORT).show()
            return false
        }
        
        val parentPath = oldFile.parent ?: return false
        val newFile = File(parentPath, newName)
        
        // Vérifier que le nom n'est pas déjà utilisé
        if (newFile.exists()) {
            Toast.makeText(context, "Un fichier avec ce nom existe déjà", Toast.LENGTH_SHORT).show()
            return false
        }
        
        // 1. MÉTHODE PRINCIPALE: Utiliser directement la méthode de renommage standard
        val success = oldFile.renameTo(newFile)
        
        // Si le renommage a réussi, mettre à jour MediaStore
        if (success) {
            try {
                // Sur Android 10+, utiliser une approche plus moderne avec MediaStore
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, newName)
                        put(MediaStore.Images.Media.RELATIVE_PATH, getRelativePath(newFile))
                        put(MediaStore.Images.Media._ID, getMediaStoreId(contentResolver, photo.uri))
                    }
                    contentResolver.update(photo.uri, values, null, null)
                } else {
                    // Pour les anciennes versions, mise à jour standard
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, newName)
                        put(MediaStore.Images.Media.DATA, newFile.absolutePath)
                    }
                    contentResolver.update(photo.uri, values, null, null)
                }
                
                // Notifier le système du changement
                MediaScannerHelper.scanFile(context, newFile)
                
                // Tout s'est bien passé
                callback.onRenameSuccess(newName)
                callback.onRenameComplete(true)
                return true
            } catch (e: Exception) {
                // Le fichier a été renommé mais il y a eu un problème avec MediaStore
                // On considère quand même que c'est un succès, mais on log l'erreur
                android.util.Log.e("PhotoRenamer", "Erreur MediaStore: ${e.message}")
                callback.onRenameSuccess(newName)
                callback.onRenameComplete(true)
                return true
            }
        }
        
        // 2. MÉTHODE ALTERNATIVE: Si le renommage direct a échoué mais qu'on est sur Android 10+
        // On tente d'utiliser directement MediaStore pour renommer
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, newName)
                    // Marquer comme 'en attente' pendant l'opération
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                
                // Mettre à jour le MediaStore
                contentResolver.update(photo.uri, values, null, null)
                
                // Marquer comme plus en attente
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                contentResolver.update(photo.uri, values, null, null)
                
                // Vérifier si le fichier a bien été renommé
                if (newFile.exists()) {
                    callback.onRenameSuccess(newName)
                    callback.onRenameComplete(true)
                    return true
                }
            } catch (e: Exception) {
                // Échec de la méthode MediaStore
                android.util.Log.e("PhotoRenamer", "Erreur MediaStore: ${e.message}")
            }
        }
        
        // 3. MÉTHODE DE DERNIER RECOURS: Si tout a échoué, on utilise copier/supprimer
        // mais on préserve les métadonnées autant que possible
        try {
            // Récupérer les métadonnées avant la copie
            val lastModified = oldFile.lastModified()
            val dateAdded = getDateAddedFromMediaStore(contentResolver, oldFile)
            val dateCreated = getDateCreatedFromMediaStore(contentResolver, oldFile)
            
            // Copier le fichier
            oldFile.inputStream().use { input ->
                newFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            
            // Vérifier que la copie a réussi
            if (newFile.exists() && newFile.length() == oldFile.length()) {
                // Restaurer la date de modification
                newFile.setLastModified(lastModified)
                
                // Supprimer l'original
                oldFile.delete()
                
                // Mettre à jour MediaStore
                try {
                    // Supprimer l'ancienne entrée
                    contentResolver.delete(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        "${MediaStore.Images.Media.DATA} = ?",
                        arrayOf(oldFile.absolutePath)
                    )
                    
                    // Ajouter la nouvelle entrée avec les dates préservées
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DATA, newFile.absolutePath)
                        put(MediaStore.Images.Media.DISPLAY_NAME, newName)
                        put(MediaStore.Images.Media.MIME_TYPE, getMimeType(newName))
                        put(MediaStore.Images.Media.DATE_MODIFIED, lastModified / 1000)
                        
                        // Préserver les dates originales
                        if (dateCreated > 0) {
                            put(MediaStore.Images.Media.DATE_TAKEN, dateCreated)
                        }
                        if (dateAdded > 0) {
                            put(MediaStore.Images.Media.DATE_ADDED, dateAdded / 1000)
                        }
                    }
                    
                    contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    MediaScannerHelper.scanFile(context, newFile)
                    
                    callback.onRenameSuccess(newName)
                    callback.onRenameComplete(true)
                    return true
                } catch (e: Exception) {
                    // Le fichier a été renommé mais il y a eu un problème avec MediaStore
                    android.util.Log.e("PhotoRenamer", "Erreur MediaStore: ${e.message}")
                    callback.onRenameSuccess(newName)
                    callback.onRenameComplete(true)
                    return true
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("PhotoRenamer", "Erreur dernière méthode: ${e.message}")
        }
        
        // Si tout a échoué
        Toast.makeText(context, "Impossible de renommer le fichier", Toast.LENGTH_SHORT).show()
        return false
    }
    
    /**
     * Récupère la date d'ajout d'un fichier depuis MediaStore
     */
    private fun getDateAddedFromMediaStore(contentResolver: ContentResolver, file: File): Long {
        try {
            val cursor = contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Images.Media.DATE_ADDED),
                "${MediaStore.Images.Media.DATA} = ?",
                arrayOf(file.absolutePath),
                null
            )
            
            cursor?.use {
                if (it.moveToFirst()) {
                    val columnIndex = it.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
                    if (columnIndex != -1) {
                        return it.getLong(columnIndex) * 1000 // Convertir en millisecondes
                    }
                }
            }
        } catch (e: Exception) {
            // Ignorer l'erreur
        }
        
        return 0
    }
    
    /**
     * Récupère la date de création (prise de vue) d'un fichier depuis MediaStore
     */
    private fun getDateCreatedFromMediaStore(contentResolver: ContentResolver, file: File): Long {
        try {
            val cursor = contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Images.Media.DATE_TAKEN),
                "${MediaStore.Images.Media.DATA} = ?",
                arrayOf(file.absolutePath),
                null
            )
            
            cursor?.use {
                if (it.moveToFirst()) {
                    val columnIndex = it.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN)
                    if (columnIndex != -1) {
                        return it.getLong(columnIndex)
                    }
                }
            }
        } catch (e: Exception) {
            // Ignorer l'erreur
        }
        
        return 0
    }
    
    /**
     * Obtient l'ID MediaStore à partir d'une URI
     */
    private fun getMediaStoreId(contentResolver: ContentResolver, uri: Uri): Long {
        var id = 0L
        try {
            contentResolver.query(uri, arrayOf(MediaStore.Images.Media._ID), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                    id = cursor.getLong(idColumn)
                }
            }
        } catch (e: Exception) {
            // Ignorer les erreurs
        }
        return id
    }
    
    /**
     * Obtient le chemin relatif d'un fichier pour MediaStore
     */
    private fun getRelativePath(file: File): String {
        val path = file.absolutePath
        val dcimIndex = path.indexOf("/DCIM/")
        
        return if (dcimIndex != -1) {
            "DCIM/" + path.substring(dcimIndex + 6, path.lastIndexOf("/"))
        } else {
            val picturesIndex = path.indexOf("/Pictures/")
            if (picturesIndex != -1) {
                "Pictures/" + path.substring(picturesIndex + 10, path.lastIndexOf("/"))
            } else {
                ""
            }
        }
    }

    private fun getMimeType(fileName: String): String {
        val extension = fileName.substring(fileName.lastIndexOf(".") + 1).lowercase(Locale.ROOT)
        return when (extension) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "heic" -> "image/heic"
            else -> "image/*"
        }
    }
}
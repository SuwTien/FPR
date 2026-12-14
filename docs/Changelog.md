# Changelog FastPhotosRenamer

## 14 décembre 2026 - Version 1.1.12 - Export Excel

### Ajouts
- **Exporter (Excel)** en tête du menu ⋮ : crée dans le dossier affiché un nouveau fichier `Photos_<dossier>.xlsx`
  avec un onglet « Photo » identique à celui de la macro VBA (titre « Annexes », colonnes ID / Photo / Horodatage,
  largeurs 5 / 60 / 30, lignes de 235 pt, photos de 300 pt de large recadrées à 225 pt, impression portrait sur
  une page de large, feuille protégée par le même mot de passe).
- ID = nom de la photo sans extension, photos triées dans l'ordre naturel (2 avant 10).
- Date de prise de vue (EXIF) incrustée en bas à gauche de la photo et reprise dans « Prise le : … ».
- Les photos d'origine ne sont pas modifiées. Boutons « Ouvrir » et « Partager » à la fin de l'export.


## 28 janvier 2026 - Version 1.1.11 - Scroll infini automatique

### Améliorations
- **Scroll infini automatique** : Remplacement du bouton "Charger plus" par un chargement automatique au scroll
- Chargement anticipé des photos (déclenchement à -5 éléments de la fin)
- Amélioration de l'expérience utilisateur lors du parcours de grandes bibliothèques (300+ photos)
- Indicateur de chargement discret en bas de la grille/liste

### Technique
- Implémentation de `LazyGridState` et `LazyListState` pour la détection du scroll
- Utilisation de `snapshotFlow` pour un chargement réactif et performant
- Conservation des performances : LazyGrid ne charge que les éléments visibles

## 27 janvier 2026 - Version 1.1.10 - Nettoyage technique

### Ajouts
- Création de `MediaScannerHelper.kt` - utilitaire moderne pour scanner les fichiers médias
  - Compatible Android 8+ (minSdk 26)
  - Utilise `MediaScannerConnection.scanFile()` pour Android 10+
  - Fallback sur deprecated broadcast seulement pour Android 8-9
  - Supporte le scan de fichiers individuels ou en batch

### Améliorations
- **PhotoManager** : Nettoyage et optimisation
  - Suppression du code mort dans `deletePhoto()`
  - Simplification de la logique de suppression (2 méthodes au lieu de 3)
  - Remplacement des deprecated broadcasts par `MediaScannerHelper`
  - Amélioration du logging : `Log.e()` avec tag "PhotoManager" au lieu de `printStackTrace()`
  - Fix de compatibilité pagination pour Android 8-10 (LIMIT/OFFSET non supporté dans MediaStore)
  
- **PhotoRenamer** : Nettoyage du code
  - Suppression des imports inutilisés (`ContextCompat`, `DocumentFile`)
  - Remplacement des deprecated broadcasts par `MediaScannerHelper`
  - Suppression des paramètres inutilisés dans `getDateAdded/CreatedFromMediaStore()`
  - Simplification de la vérification des permissions

- **FolderManager** : Optimisation
  - Suppression du paramètre `context` inutilisé dans `loadAvailableFolders()`

- **FilePathUtils** : Mise à jour
  - Remplacement de `toLowerCase()` deprecated par `lowercase()`

### Corrections
- Fix erreur "Invalid token LIMIT" sur Android 8-10 lors du chargement des photos
- Amélioration de la compatibilité multi-versions Android (8 à 14)

### Technique
- Logging structuré et consistant dans toute l'application
- Suppression de toutes les APIs deprecated
- Code plus maintenable et documenté

---

## 21 avril 2025 - Refactorisation Phase 2

### Ajouts
- Création de la classe `PhotoManager` dans le package `storage` qui centralise toutes les opérations liées aux photos
  - Gestion du chargement et de la pagination des photos
  - Fonctions de renommage et de suppression de photos
  - Fonctions d'import et de déplacement des photos
  - Utilisation des coroutines Kotlin pour les opérations asynchrones
  - Callbacks pour informer des résultats des opérations

- Création de la classe `FolderManager` dans le package `storage` qui centralise toutes les opérations liées aux dossiers
  - Gestion du chargement de la liste des dossiers disponibles
  - Fonctions de création de dossiers
  - Fonctions de vérification et de navigation des dossiers
  - Utilisation des coroutines Kotlin pour les opérations asynchrones

### Modifications
- Refactorisation du `PhotosViewModel` pour déléguer les opérations au `PhotoManager` et au `FolderManager`
  - Réduction du couplage et meilleure séparation des responsabilités
  - Simplification des méthodes en remplaçant le code direct par des appels aux managers
  - Conservation de la gestion de l'état de l'application (UI state) dans le ViewModel

### Suppressions
- Le fichier `PhotoPaginator.kt` a été supprimé car ses fonctionnalités sont intégrées dans `PhotoManager`

### Prochaines étapes
- Tester l'application après ces refactorisations pour s'assurer qu'il n'y a pas de régressions
- Implémenter le Repository Pattern pour améliorer davantage l'architecture
- Moderniser la gestion asynchrone avec Kotlin Flow
# FastPhotosRenamer - AI Coding Agent Instructions

## Project Overview
FastPhotosRenamer is a lightweight Android photo renaming app built with Jetpack Compose and Kotlin. The app focuses on efficient photo management in DCIM folders with pagination, fullscreen viewing, and batch operations.

## Architecture (MVVM Pattern)

### Core Components
- **Model**: `PhotoModel` - represents photos with uri, name, path, and file reference
- **ViewModel**: `PhotosViewModel` - orchestrates UI state via Kotlin StateFlow (no LiveData)
- **View**: Jetpack Compose screens in `ui/screens/`

### Separation of Concerns (Post-Refactoring)
The codebase recently completed Phase 2 refactoring. Business logic has been extracted from `PhotosViewModel` into specialized managers:

- **`PhotoManager`** (`storage/PhotoManager.kt`): All photo operations (load, rename, delete, import, pagination)
  - Pagination: `PAGE_SIZE = 30`, returns `Pair<List<PhotoModel>, Boolean>` (photos, hasMore)
  - State management via `MutableStateFlow` for `isRenameOperationInProgress`
- **`FolderManager`** (`storage/FolderManager.kt`): Folder operations (list, create, navigate)
  - Manages `availableFolders` and `shouldOpenFolderDropdown` state
- **`PhotoRenamer`** (`storage/PhotoRenamer.kt`): Low-level renaming with callbacks
  - Handles MediaStore operations, permission checks, DCIM/Camera special cases
  - **SD card renaming is explicitly disabled** - shows toast, returns false
- **`FilePathUtils`** (`utils/FilePathUtils.kt`): Path normalization, folder detection

### ViewModel Responsibility
`PhotosViewModel` now focuses on UI state only:
- Aggregates flows from managers (exposes `PhotoManager.isRenameOperationInProgress`, `FolderManager.availableFolders`)
- Manages screen states: `photos`, `selectedPhoto`, `currentFolder`, `fullscreenMode`, pagination states
- Delegates operations to managers: `PhotoManager.loadPhotosPageFromFolder()`, `FolderManager.createNewFolder()`

## Critical Patterns

### File Path Handling
Always use `FilePathUtils.normalizePath()` for path comparisons. Special folders:
- Camera folder: `FilePathUtils.getCameraFolderPath()` → `/storage/emulated/0/DCIM/Camera`
- App folder: `FilePathUtils.getAppFolderPath()` → `/storage/emulated/0/DCIM/FPR`
- Check with `FilePathUtils.isCameraFolder(path)`

### Pagination Pattern
Photos load in pages of 30 via `PhotoManager.loadPhotosPageFromFolder(context, folderPath, offset, limit)`:
```kotlin
val (newPhotos, hasMore) = PhotoManager.loadPhotosPageFromFolder(context, folderPath, offset, PAGE_SIZE)
_photos.value = if (reset) newPhotos else _photos.value + newPhotos
_hasMorePhotos.value = hasMore
```

### Renaming with Callbacks
`PhotoRenamer` uses callback interface (NOT Flows yet - planned for Phase 3):
```kotlin
PhotoRenamer.renamePhoto(context, photo, newName, object : PhotoRenamer.RenameCallback {
    override fun onRenameSuccess(newName: String) { /* update UI */ }
    override fun onRenameInProgress(inProgress: Boolean) { /* loading state */ }
    override fun onRenameComplete(reloadPhotos: Boolean) { /* refresh list */ }
})
```

### Storage Limitations
- **Internal storage only**: SD card operations blocked with toast message
- DCIM/Camera photos require special handling (see `PhotoRenamer.renameDCIMCameraPhoto()`)
- Permissions: Android 11+ requires `MANAGE_EXTERNAL_STORAGE`, Android 10- uses scoped storage

## UI Structure (Jetpack Compose)

### Screen Navigation
`MainScreen.kt` orchestrates screen state:
- `PhotoGridScreen`: Grid view with pagination (LazyVerticalGrid)
- `PhotoDetailScreen`: Single photo rename/delete
- `PhotoFullscreenScreen`: Swipeable fullscreen gallery with gestures

### State Collection Pattern
Screens collect StateFlow with `collectAsState()`:
```kotlin
val photos by viewModel.photos.collectAsState()
val isLoading by viewModel.isLoading.collectAsState()
```

### Folder Picker
`FolderPickerDialog` (in `storage/` not `ui/components/`) shows available folders sorted by last modified (Camera first, then FPR subfolders descending)

## Development Workflows

### Building
- **Debug build**: Use Android Studio or `./gradlew assembleDebug`
- **Release build**: Configured with simple keystore (`release.keystore`, password: `android`)
  - ProGuard enabled: `proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")`
- **Version management**: Update `versionCode` and `versionName` in `app/build.gradle.kts`

### Testing
Currently no automated tests (Phase 4 goal). Test manually focusing on:
- Pagination: Load 30+ photos, scroll to trigger `loadMorePhotos()`
- Renaming: Test in Camera folder vs FPR subfolders, verify MediaStore updates
- Fullscreen: Swipe gestures, back navigation preserves grid state

### Dependencies
Version catalog in `gradle/libs.versions.toml`:
- Compose BOM: 2024.04.01
- Kotlin: 2.0.0, AGP: 8.9.0
- Key libs: Coil 2.5.0 (image loading), Accompanist System UI Controller 0.32.0

## Project-Specific Conventions

### French Documentation
Documentation in `docs/` is in French (team preference), but code (classes, variables, comments) uses English

### Naming
- Packages: `fr.bdst.fastphotosrenamer.*`
- Screens: `*Screen.kt` (e.g., `PhotoGridScreen.kt`)
- Managers: `*Manager` objects (singletons via `object` keyword)

### Coroutine Usage
- Managers use `withContext(Dispatchers.IO)` for blocking operations
- ViewModel launches with `viewModelScope.launch`
- No explicit Job management (rely on viewModelScope cancellation)

## Current State & Next Steps

### Completed (Phase 2 - April 2025)
✅ Extracted `PhotoManager` and `FolderManager` from ViewModel
✅ Deleted obsolete `PhotoPaginator` class
✅ Centralized path handling in `FilePathUtils`

### In Progress (Phase 3 - Planned)
❌ Implement Repository Pattern for data abstraction
❌ Convert callbacks to Kotlin Flow (replace `PhotoRenamer.RenameCallback`)
❌ Add Repository interfaces in `repository/` package

### Known Issues
- SD card operations disabled (architecture decision - see `PhotoRenamer.renamePhoto()` line 52-61)
- No rotation bug fixes logged (see `docs/BugRotation.md`)

## Key Files to Reference
- **Architecture overview**: `docs/AppDescription.md`, `docs/TechnicalReference.md`
- **Refactoring roadmap**: `docs/RefactoringPlan.md`
- **Changes log**: `docs/Changelog.md`
- **Collaboration tone**: `docs/CollabRules.md` (informal, French "tu" form)

## Questions for Clarification
When unsure about architectural decisions, check:
1. Is this a UI concern (keep in ViewModel) or business logic (extract to manager)?
2. Does it need async handling? Use `suspend` functions with `withContext(Dispatchers.IO)`
3. Should it persist state? Use `StateFlow` in managers, expose to ViewModel

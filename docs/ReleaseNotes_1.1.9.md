# Release Notes - Version 1.1.10

## 📦 Pour le Play Store (Français)

### Quoi de neuf dans cette version

🔧 **Améliorations techniques**
- Meilleure compatibilité avec Android 8 à 14
- Optimisation du chargement des photos
- Correction d'un bug mineur sur certains appareils Android 10

🛡️ **Stabilité et performances**
- Code modernisé pour plus de fiabilité
- Amélioration de la gestion des erreurs
- Application plus stable et fluide

Cette mise à jour est 100% technique - aucun changement visible dans l'interface, mais tout fonctionne mieux sous le capot ! 🚀

---

## 📦 Play Store Release Notes (English - if needed)

### What's New

🔧 **Technical Improvements**
- Better compatibility with Android 8 to 14
- Photo loading optimization
- Fixed minor bug on some Android 10 devices

🛡️ **Stability & Performance**
- Modernized codebase for better reliability
- Improved error handling
- More stable and smoother app

This update is 100% technical - no visible interface changes, but everything works better under the hood! 🚀

---

## 📋 Version technique complète (pour développeurs)

### Ajouts
- Création de `MediaScannerHelper` - remplacement des APIs deprecated
- Support moderne de MediaScanner pour Android 10+
- Logging structuré avec tags consistants

### Corrections
- Fix "Invalid token LIMIT" sur Android 8-10
- Suppression du code mort dans PhotoManager
- Nettoyage des imports inutilisés

### Améliorations
- PhotoManager : simplification de deletePhoto(), amélioration du logging
- PhotoRenamer : suppression APIs deprecated, optimisation permissions
- FolderManager : nettoyage paramètres inutilisés
- FilePathUtils : mise à jour toLowerCase() → lowercase()

### Technique
- Build : Version 1.1.10 (versionCode 19)
- Compatibilité : Android 8.0+ (API 26+)
- Target SDK : 34 (Android 14)

# Notes de version 1.1.11 - Restauration du scroll infini

## Correctifs

### Restauration du scroll infini automatique
Le comportement d'origine a été restauré : le chargement des photos se fait maintenant automatiquement lors du défilement, sans nécessiter de cliquer sur un bouton. Cette fonctionnalité avait été temporairement remplacée par un bouton "Charger plus" lors de la refactorisation du code.

### Navigation fluide
Parcourez à nouveau vos bibliothèques de photos de manière naturelle et sans interruption, comme dans les versions précédentes.

---

## Améliorations techniques
- Nouvelle implémentation simplifiée avec `snapshotFlow` et états de scroll natifs
- Code plus maintenable que l'ancien système `PhotoPaginator`
- Conservation des performances : pagination par blocs de 30 photos

---

Cette mise à jour corrige une régression d'ergonomie introduite lors du nettoyage technique de la version 1.1.10.

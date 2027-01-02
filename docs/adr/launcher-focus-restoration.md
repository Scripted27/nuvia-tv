# Restauration de la navigation du lanceur

Le lanceur conserve les identifiants de focus de la grille, de la rangée de favoris et des réglages dans l’état sauvegardé Android. Les écrans Home et Apps signalent à l’hôte la clé stable de la carte qui reçoit le focus, même sans activation. Le callback optionnel ne lance aucune application. Les écrans gardent leur sélection de repli quand une clé n’existe plus.

En cas de recréation, les pages Applications et Réglages sont restaurées. Une nouvelle intention HOME revient à l’accueil. La page Live revient à l’accueil pendant une recréation pour éviter de redémarrer une session sans nouvelle découverte. Aucun média, jeton, journal ou consentement n’entre dans l’état de navigation. Un arrêt forcé ou une suppression de tâche ne garantit pas la restitution de cet état.

Les tests JVM couvrent le choix de page et le test Compose vérifie la remontée d’un mouvement D-pad sans activation. La recréation réelle et la navigation prolongée sur matériel restent à qualifier.

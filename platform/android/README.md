# platform:android — fondations Android TV (NUV-NOI-001)

Périmètre Noisette : `platform/android/**`, `app/**`, persistance Android.
Aucune logique graphique, aucun root, aucune API cachée, aucun contournement
OEM, aucune permission.

## Contenu
- `AndroidAppCatalog` : découverte MAIN/LEANBACK_LAUNCHER puis MAIN/LAUNCHER,
  visibilité ciblée par `<queries>`, noms/identifiants/activités, icônes à la
  demande. Échec = `Unavailable`, jamais un catalogue vide déguisé.
- `AndroidAppLauncher` : lancement explicite par composant, résultats
  Started / NotFound / Denied / Unavailable distingués avant démarrage.
- `packageChanges()` : installations, désinstallations, remplacements,
  modifications, via broadcasts publics, collecté seulement quand l'hôte
  est démarré.
- `LauncherPreferencesRepository` : favoris, ordre, thème opaque, dernier
  lancement, élagage après désinstallation, DataStore local hors ligne.
- `CatalogCache` : dernier catalogue persisté, ouverture hors ligne et
  après mort du processus.
- `platformCapabilities()` / `homeRoleRequestIntent()` /
  `homeSettingsIntent()` : capacités prouvées par requêtes publiques,
  rôle HOME demandé au système, jamais forcé.

## Restrictions Android documentées
- Android 11+ : sans `QUERY_ALL_PACKAGES` (refusé par principe), seuls les
  points d'entrée déclarés dans `<queries>` sont visibles. Une application
  sans MAIN/LEANBACK_LAUNCHER ni MAIN/LAUNCHER est invisible, c'est voulu.
- Utilisateur courant uniquement : les profils secondaires et le profil
  géré ne sont pas énumérés au MVP (contrat core:model).
- Rôle HOME : RoleManager à partir d'API 29, décision de l'utilisateur dans
  l'UI système ; certains OEM restreignent le choix, repli réglages HOME.
  Aucun forçage ADB sur appareil utilisateur.
- Lancement : une activité non exportée ou désactivée donne `Denied` ;
  une application désinstallée entre l'affichage et le clic donne
  `NotFound` et le catalogue est rafraîchi.
- Icônes : `loadIcon` peut renvoyer l'icône par défaut du système ; aucun
  artwork n'est inventé.
- Live/HDMI/CEC/volume : rien n'est annoncé sans source réellement
  exploitable prouvée sur l'appareil.

## Points d'intégration
- Amande (interface) : consomme `DiscoveredApp`, `CatalogSnapshot`,
  favoris/ordre et `packageChanges()` ; le focus et les composants restent
  au moteur via design:bridge.
- Lumo (mises à jour) : l'installation passera par PackageInstaller et le
  consentement système (voir docs/adr/updates.md) ; ce module ne télécharge
  rien et ne demande aucune permission d'installation. Coordination à
  confirmer avant tout ajout de service de mise à jour ici.
- Intégrateur/architecte : câblage racine minimal ajouté pour compiler
  (settings, catalogue de versions, plugins racine) — voir PR, à ratifier
  ou reprendre dans le lot M0.

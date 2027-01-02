# platform:android — fondations Android TV (NUV-NOI-001)

Périmètre couche plateforme : `platform/android/**`, `app/**`, persistance Android.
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
- couche interface (interface) : consomme `DiscoveredApp`, `CatalogSnapshot`,
  favoris/ordre et `packageChanges()` ; le focus et les composants restent
  au moteur via design:bridge.
- contrats qualité (mises à jour) : `InstalledAppInfoProvider` en lecture seule
  (versionCode Long, versionName, empreintes SHA-256 des certificats de
  signature installés, `canRequestPackageInstalls()` en simple requête).
  Aucune permission ajoutée, aucune installation depuis ce module :
  téléchargement, vérifications, PackageInstaller et consentement système
  restent dans feature:updates ; `REQUEST_INSTALL_PACKAGES` est une
  décision architecte/propriétaire seulement.
- Intégrateur/architecte (intégration hôte) : câblage Gradle racine et design:bridge
  sous sa coordination. Le câblage racine essayé dans cette PR a été retiré :
  il cassait la CI core:model (runner sans setup Android dédié, run
  53160668032 en échec contre base 223cc65 verte). À brancher par
  l'architecte : include(":platform:android", ":app"), plugins
  com.android.application/library + org.jetbrains.kotlin.android
  (AGP 9.4.1 selon baseline moteur, Kotlin 2.5.0), catalogue
  datastore-preferences 1.1.7, kotlinx-coroutines-android 1.9.0,
  androidx.test.ext:junit 1.2.1, androidx.test:runner 1.6.2 ;
  compileSdk/targetSdk 36, minSdk 24 dans les modules.

## Intégration (mode intégration, après NUV-NOI-001)

### Adaptateur sans perte DiscoveredApp -> LauncherApp (couche interface)
`LauncherApp` (core:model) ne porte que identité + label : un
`map { it.toLauncherApp() }` perdrait `isTvApp`. L'adaptateur couche plateforme
`LauncherCatalogEntry` (platform:android, aucun changement core:model)
porte le contrat commun **et** `isTvApp`, l'état favori et son rang :
`discovered.toCatalogEntries(preferences)`, retour exact par
`entry.toDiscoveredApp()`. Favoris d'abord dans l'ordre stocké, puis le
reste en ordre de découverte. Identité stable = package + activité :
label/icône/version peuvent changer sans perdre le favori ; une activité
renommée est une autre identité, jamais fusionnée en silence.

### InstalledAppInfoProvider — usage par contrats qualité (feature:updates)
Lecture seule, aucune permission, aucune installation depuis ce module :
```kotlin
val provider: InstalledAppInfoProvider = AndroidInstalledAppInfoProvider(context)
val installed = provider.ownAppInfo()          // null si absent (utilisateur courant)
val newer = installed != null && release.versionCode > installed.versionCode
val sameSigner = installed?.signingCertificateSha256?.contains(release.certSha256) == true
val mayRequest = provider.canRequestPackageInstalls() // simple requête, ne déclare rien
```
- `versionCode` est un `Long` (longVersionCode API 28+, élargi avant).
- `signingCertificateSha256` : empreintes SHA-256 hex minuscules des
  certificats de signature **installés** (historique complet si un seul
  signataire, signataires actuels si plusieurs). À comparer à l'empreinte
  attendue de la release avant tout téléchargement/installation.
- `canRequestPackageInstalls()` répond sans déclarer
  `REQUEST_INSTALL_PACKAGES` ; déclarer cette permission et installer via
  PackageInstaller restent feature:updates + décision architecte/propriétaire.
- Appeler hors thread principal (requêtes PackageManager), traiter `null`
  comme « non installé pour l'utilisateur courant », jamais comme version 0.

### Retour au launcher et rafraîchissement après installation
L'hôte rafraîchit le catalogue : à la création, à chaque `onResume`
(retour d'un flux d'installation/mise à jour système), à la re-livraison
HOME (`onNewIntent`) et sur chaque broadcast package collecté pendant
qu'il est démarré (`packageChanges()` : ADDED/REMOVED/CHANGED/REPLACED).
Un rafraîchissement frais réussi met à jour le cache hors ligne et élague
les favoris dont l'identité exacte package+activité a disparu
(`pruneFavouritesToCatalogue`). Jamais d'élagage depuis le cache : une
absence en cache ne prouve rien. Échec de découverte = catalogue en cache
affiché, ou `Unavailable` si rien n'a jamais été mis en cache.

### Survie des favoris/ordre/préférences au remplacement de l'APK
Les données vivent dans le DataStore privé de l'application
(`launcher_preferences`). Android conserve normalement les données lors
d'un remplacement **même package + signature compatible + versionCode
non inférieur**, pour le même utilisateur : favoris, ordre, thème et
dernier lancement sont alors relus tels quels (prouvé côté couche données
par les tests de recréation de repository, JVM et instrumentés).
Ce n'est **pas** garanti dans tous les scénarios, et rien ici ne le
suppose : désinstallation préalable, effacement des données, changement
de signature (installation refusée ou données perdues selon le parcours),
changement d'utilisateur/profil, ou restauration incomplète peuvent les
perdre. Aucune sauvegarde externe n'est inventée : si le propriétaire veut
une survie au-delà, c'est une décision d'architecte (export/restauration).
Après remplacement, le premier rafraîchissement frais réconcilie les
favoris avec le catalogue réel (identités disparues élaguées, ordre des
survivants inchangé).

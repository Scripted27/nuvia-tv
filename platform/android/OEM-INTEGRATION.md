# NUV-NOI-006 — Intégration système / constructeur (couche plateforme)

Base : `f3d7aed` (PR7, NUV-NOI-005), branche empilée
la branche de plateforme correspondante, PR brouillon. Périmètre :
`platform/android/**` uniquement. Aucun Gradle racine, aucun contrat
`core:model`, aucune fusion, aucune dépense, aucune publication, aucun
contournement. Le module ne déclare **aucune permission**.

## Ce qui est livré

Package `io.nuvia.tv.platform.oem`, logique pure testable en JVM +
implémentation Android par API publiques uniquement.

1. **Découverte extensible des réglages système**
   (`OemSettingsRegistry`) : candidats = données (actions publiques
   AOSP ou adaptateurs vérifiés), registre extensible à l'exécution,
   doublons rejetés. Un réglage n'est offert qu'après résolution live
   sur l'appareil (`OemAvailability.AVAILABLE`). Résolution en échec =
   `UNKNOWN`, jamais « absent ». Candidat non vérifié sur matériel =
   `UNVERIFIED`, inventaire seulement, jamais offert (cas du menu image
   OEM : aucune action publique standard n'existe).
2. **Adaptateurs par famille** (`OemProfileClassifier`, règles
   extensibles par priorité) : Google TV (launcherx résolu), Android TV
   (leanback), AOSP TV (service TIF sans coque leanback), Fire OS
   (feature Amazon / constructeur), formes TV / box / projecteur /
   stick. Classification sur signaux observés seulement ; inconnu reste
   inconnu, aucune marque codée en dur comme hypothèse. Un adaptateur
   constructeur vérifié s'enregistre avec son composant exact, sa
   famille et sa preuve matérielle (`VERIFIED_ON_HARDWARE` exige un
   composant explicite).
3. **Projection** : réglages cast publics résolus live
   (`public:projection-cast`), distincts de la capture MediaProjection
   (consentement par session, jamais requis par le launcher).
4. **Matrice permissions/capacités** (`oemCapabilityMatrix`, 20 lignes) :
   chaque capacité classée `NONE / NORMAL / RUNTIME / SPECIAL_ACCESS /
   SESSION_CONSENT / ADB_OPTIONAL_EXTERNAL / PRIVILEGED_REFUSED`, avec
   repli obligatoire et propriétaire. Les lignes privilégiées
   (`QUERY_ALL_PACKAGES`, TV input privilégié, `WRITE_SECURE_SETTINGS`,
   service d'accessibilité) sont documentées pour être **refusées**,
   jamais demandées ; même « accordées » par erreur, elles ne sont
   jamais effectives.
5. **Adaptation dynamique** : états ré-observés à chaque lecture
   (`checkSelfPermission`, `canDrawOverlays`,
   `canRequestPackageInstalls` en lecture seule, rôle HOME via
   RoleManager API 29+), diff typé accord / refus / **révocation** /
   perte / apparition, ensemble effectif recalculé depuis le dernier
   instantané seulement — une révocation retire la capacité
   immédiatement, aucun accord n'est mis en cache. Disparition
   dynamique d'un réglage : diff d'inventaire + re-résolution au
   lancement (`Vanished` / `NotOfferable` / `Denied` distincts).
6. **Inventaire pour couche interface** (`OemSettingsInventory`) : données pures,
   aucun Compose, aucun type Android. couche interface affiche les lignes
   `offerable`, renvoie l'`id` opaque, la plateforme lance. Les lignes
   indisponibles/non vérifiées restent dans l'inventaire complet pour
   diagnostic mais sont marquées non offerables : l'UI les omet au lieu
   d'afficher des lignes mortes. Le diff d'inventaire signale les
   disparitions pour la restauration du focus.

## Coordination

- **contrats qualité (ADB, NUV-LUM-004)** : la ligne `diagnostics.extended`
  (`ADB_OPTIONAL_EXTERNAL`) est la seule surface ADB de la matrice.
  Ce module ne sonde pas ADB et n'ouvre aucun shell : état `UNKNOWN`
  ici, contrats qualité possède la sonde des accords réels, le consentement et la
  révocation. L'absence d'ADB ne bloque jamais l'APK standard.
  `updates.install-request` reste en lecture seule
  (`canRequestPackageInstalls`) ; l'autorisation de déclarer
  `REQUEST_INSTALL_PACKAGES` reste une décision architecte/propriétaire.
- **couche interface** : consomme `OemSettingsInventory` + `diffInventory`,
  aucun appel plateforme direct, aucun Compose dans ce module.
- **moteur UI** : surface vidéo générique inchangée ; ce module ne
  contient aucune logique graphique.

## Preuves exécutées

- Compilation `kotlinc 2.5.0` / JDK 17 contre `android.jar` API 36 :
  `core:model` + package `oem` + tests, OK ; test instrumenté compilé
  contre AndroidX Test (ext junit 1.2.1, core 1.7.0, monitor, runner),
  OK, non exécuté sur boîtier dans cette passe.
- Tests JVM exécutés : **20/20 verts** (`OemIntegrationTest`) —
  classification Google TV / Android TV / Fire OS / AOSP / projecteur /
  inconnu, règle extensible, résolution disponible/indisponible,
  non-vérifié jamais offert, échec de résolution = inconnu, candidat
  hors famille, doublon rejeté, préférence public standard, inventaire
  + disparition dynamique, lancement démarré/disparu/non offerable/
  refusé, matrice exhaustive et privilégié jamais demandable ni
  effectif, révocation retirant l'effectif, diff refus/accord/perte.
- CI tête exacte : voir la PR empilée (à relever sur le commit poussé).

## Matrice matérielle restante (non prouvée, rien d'inventé)

| Appareil | État | Reste à prouver |
|---|---|---|
| MiBox MiTV-AFMU0, Android 14 API 34 | Baseline lecture seule NUV-NOI-004 du 2027-01-01 17:17 (HOME launcherx, `io.nuvia.tv` absent alors) | Inventaire réel des réglages résolus, profil classifié, états de capacités, lancement sources/image/son/projection — sous NUV-NOI-004 après APK, annonce et accusés |
| TV HDMI Google TV | Non testée | Profil, sources, menu image OEM vérifié ou non |
| TV DVB/TNT | Non testée | Tuner, fallback constructeur |
| AOSP TV | Non testée | Classification, réglages publics |
| Projecteur Android TV | Non testé | Forme projecteur, sources, image |
| Fire TV stick / TV | Non testés | Famille Fire OS, adaptateurs vérifiés |
| Box Android TV non-Google | Non testée | Profil, projection |

Aucun adaptateur constructeur n'est déclaré vérifié dans cette passe :
les seuls candidats offerables sont les actions publiques résolues live.
Chaque adaptateur futur exige appareil/build exact, composant exact,
capture/journal et résultat consigné avant de passer
`VERIFIED_ON_HARDWARE`.

## Complétion NUV-NOI-006 — 6 lots (ordre architecte)

1. **Adaptateur `DeviceCapabilityProvider`** (`PlatformDeviceCapabilityProvider`,
   contrat `core:model` inchangé) : combine découverte TIF et sélection OEM.
   `Unsupported` / `Unavailable` / `Ready` restent distincts, une erreur de
   découverte n'est jamais un `Ready` vide, les kinds non vérifiés/inconnus
   ne sont jamais offerts, `manufacturerFallback=AVAILABLE` seulement si un
   adaptateur sources vérifié est sélectionné pour cet appareil/build exact.
2. **Registre OEM indexé appareil+build** (`VerifiedOemAdapterRegistry`) :
   clé exacte fabricant + modèle + produit + fingerprint + type de build ;
   chaque adaptateur exige composant exact, référence de preuve et date ISO
   de vérification. Aucun fallback modèle frère, build voisin ou famille :
   tout écart = adaptateur absent pour cet appareil.
3. **Sélection pure des intents** (`selectSettings`, JVM sans Android) :
   `Specific` (vérifié d'abord, puis action publique spécifique),
   `GenericFallback`, `Unverified` (inventaire seulement), `Unknown`
   (résolution en échec, jamais « absent »), `Unavailable` — distincts.
   Le menu image via réglages d'affichage est un fallback générique non
   vérifié, jamais présenté comme action image spécifique.
4. **Refus typés + `StateFlow` TvView** : refus PR7 conservés
   (`NOT_PASSTHROUGH/HIDDEN/NOT_CONNECTED/NOT_ELIGIBLE/RELEASED`), cycle de
   vie pur `TvViewStateMachine` exposé en `StateFlow<TvViewState>` par
   `PassthroughTvViewSession.state` ; seul `onVideoAvailable` de l'entrée
   courante confirme la vidéo.
5. **Tests Android-free** : `RawTvInput` (faits TIF bruts, constantes
   publiques vérifiées sur android.jar API 36), classification, hint tuner
   séparé du kind, cycle de vie, registre/sélection OEM et provider testés
   sans `android.*` ; les tests existants sont conservés.
6. **Implémentation de référence unique** : `AndroidDeviceCapabilityProvider`
   câble découverte TIF publique + registre OEM (adaptateurs vérifiés
   optionnels, gatés par identité exacte) vers le contrat core pour l'hôte.
   Rapport de compatibilité : `COMPATIBILITY-NOI006.md`.

Preuves locales de cette passe : compilation kotlinc 2.5.0/JDK 17 du
sous-ensemble pur et de la couche Android modifiée contre android.jar
API 36 OK ; tests JVM exécutés 46/46 (8 core + 8 RawTvInput/cycle de vie
+ 20 OEM existants + 6 registre/sélection + 4 provider). CI tête exacte
et SHA final : voir description PR10 mise à jour après push.

## NUV-NOI-007 — Capacités Android avancées (base PR10 `f570641`)

Extension de la **matrice unique** `oemCapabilityMatrix` (aucune matrice
concurrente) : 20 → 43 lignes, domaines applications, matériel,
stockage, affichage, audio, énergie, périphériques, accessibilité,
rôles, réglages, notifications, confidentialité. Chaque ligne porte un
canal distinct de sa classe d'accès : `STANDARD` (APK standard),
`ADB_ASSISTED` (une seule ligne, `diagnostics.extended`, contrats qualité) ou
`OEM_PRIVILEGED` (refusé). Micro, caméra, localisation et accès total
au stockage sont `policyRefused` : jamais demandables par l'APK
standard, jamais effectifs.

Observateur réel (`AndroidOemIntegration`) : les lignes `NONE` sont
sondées, jamais supposées. **Présence d'un service Android ≠ capacité
fonctionnelle réelle** (correction NOI-007) : `TvInputManager` ne
prouve aucune entrée vidéo (`sources.preview` exige au moins une
entrée passthrough observée, la vidéo restant confirmée seulement par
`onVideoAvailable` ; `sources.discover` prouve seulement un inventaire
lisible), `DisplayManager` ne prouve aucun HDR (`display.hdr` exige
des `supportedHdrTypes` non vides, `display.modes` des
`supportedModes` non vides), `AudioManager` ne prouve aucun format
(`audio.formats` exige des encodings de sortie observés,
`audio.output` des périphériques de sortie observés). Sans
information lisible : `UNKNOWN` ; ensemble fonctionnel observé vide
ou service absent : `UNAVAILABLE` (`functionalProbeState`, testé en
JVM). De même, une ligne `policyRefused` reste `effective=false`
même si un accord artificiel est rapporté, et l'observateur la rend
`DENIED` avant toute sonde ;
`usage.stats` est sondée via AppOps `OPSTR_GET_USAGE_STATS` ;
`settings.write` via `Settings.System.canWrite`, écoute notifications
via `enabled_notification_listeners`, alarme exacte via
`AlarmManager.canScheduleExactAlarms` (API 31+), rôles non-HOME via
RoleManager — lectures seules, rien n'est demandé ni écrit.

Distinction des états avec historique explicite
(`classifyPermissionState`) : non déclarée au manifeste =
`NOT_DECLARED` (cas actuel de `network.state`/`updates.download`,
zéro permission déclarée par l'app — déclaration = architecte/contrats qualité),
jamais demandée = `NOT_REQUESTED`, accordée puis retirée =
`REVOKED`, refusée = `DENIED`. Android seul ne distingue pas
« jamais demandée » de « révoquée » après coup : l'état précédent
observé est une entrée explicite, jamais devinée.

Flux dynamique `observeCapabilityStates()` : relecture périodique,
émission seulement sur changement réel (octroi, refus, révocation,
perte), aucun accord mis en cache. Interfaces : `OemCapabilitySnapshot`
+ diff typé pour contrats qualité (provisionnement), `capabilityUiRows` données
pures pour couche interface (aucun Compose ici).

Plateformes : Android TV / Google TV / AOSP TV / Fire OS restent
classifiées sur signaux observés (NUV-NOI-006) ; aucune compatibilité
n'est annoncée sans mesure sur la classe d'appareil. Matrice
matérielle restante inchangée : TV HDMI Google TV, TV DVB/TNT, AOSP
TV, projecteur, Fire TV, box non-Google — non prouvées. Preuve MiBox
des nouvelles sondes : sous NUV-NOI-004 après APK, annonce et accusés.

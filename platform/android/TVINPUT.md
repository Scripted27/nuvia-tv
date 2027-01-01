# platform:android — sources physiques TIF (NUV-NOI-005) et OEM (NUV-NOI-006)

Périmètre Noisette, base `architecture/adaptive-device-capabilities`
(`5f6f1c0`). Code dans le module déjà câblé `platform:android`, paquets
`io.nuvia.tv.platform.tvinput` et `io.nuvia.tv.platform.oem` : aucun
Gradle racine, aucun contrat `core:model` modifié, aucune permission
ajoutée au manifest. Si l'architecte préfère les modules
`platform/tvinput` + `platform/oem` du handoff, le déplacement est
mécanique (mêmes paquets) et le câblage racine reste sa décision.

## Quatre faits séparés, jamais confondus
1. **Présence** : un `TvInputInfo` existe (`Presence.PRESENT`).
2. **Connexion** : `TvInputManager.getInputState` → connecté / veille /
   déconnecté / inconnu.
3. **Éligibilité prévisualisation** : entrée passthrough = candidate
   (`TvView.tune(id, null)` tentable) ; tuner = non éligible sans
   coopération OEM ; autre = inconnu. Candidate ≠ vidéo prouvée.
4. **Vidéo effective** : uniquement `TvView` `onVideoAvailable`.
   `onVideoUnavailable(reason)`, `onContentBlocked` (protection),
   `onDisconnected`, `onConnectionFailed` sont des états distincts,
   raison conservée. Aucun contournement HDCP/DRM : le blocage système
   est rapporté tel quel.

Classification : HDMI, VGA, DVI, DisplayPort, composante, composite,
S-Video, Péritel depuis `TvInputInfo.type`. DVB/TNT n'est pas exposé par
le type public : distinction déduite du label OEM seulement
(`TNT`/`DVB-T` → TNT, autre `DVB` → DVB, sinon tuner inconnu), aide
d'affichage, jamais preuve de réception.

## Découverte et callbacks
`TvInputDiscovery.discover()` : manager absent → `Unsupported` (classe
boîtier), requête en échec/refusée → `Unavailable` (jamais une liste vide
déguisée), liste vide → `Ready(empty)` et Live masqué (cas négatif
MiBox). `observe()` émet l'inventaire courant puis un inventaire frais à
chaque `TvInputCallback` (ajout, retrait, mise à jour, changement
d'état), désinscription à l'arrêt de la collecte. Le mapping vers
`DeviceCapabilities`/`LiveInput` ne déclare jamais
`manufacturerFallback = AVAILABLE` : seul un adaptateur OEM vérifié sur
matériel (registre NUV-NOI-006, vide à ce jour) pourra le faire.

## Session TvView (prototype)
`TvViewSession` possède le cycle de vie Android, pas le cadre graphique :
Pistache fournit le slot vidéo générique/focus/badge, Amande l'UI
adaptative consommant `DeviceCapabilities.showLive`. `start()` refuse
toute source non candidate ; volume borné 0..1, muet par défaut ;
`release()` coupe le son et `reset()` la TvView, idempotent, à appeler
quand l'accueil est masqué ou la source disparaît : aucun audio/vidéo
ne survit en arrière-plan.

## Permissions réellement nécessaires
- Découverte `getTvInputList`/`getInputState`, callbacks, tune
  passthrough : **aucune permission** déclarée ni requise.
- Chaînes tuner (DVB/TNT) : exigeraient `READ_TV_LISTINGS` (dangereuse)
  et la coopération de l'entrée TV OEM ; **non demandées**, tuner donc
  non éligible en prévisualisation dans ce lot.
- Aucune permission privilégiée/signature, aucune API cachée, aucun
  root, aucun contournement OEM.

## Cas négatif MiBox et preuves restantes
Baseline MiBox MiTV-AFMU0 Android 14 API 34 relevée en NUV-NOI-004 :
aucune entrée physique attendue, Live doit rester masqué. Preuve
matérielle de ce lot : test instrumenté
`TvInputDiscoveryInstrumentedTest` écrit, à exécuter sur boîtier avec
l'APK assemblé ; validation HDMI TV, DVB TV, projecteur, Fire TV et
repli OEM restent des classes de validation distinctes, non annoncées
sans mesure (ADR adaptive-devices).

## NUV-NOI-006 — inventaire intents publics / adaptateurs OEM (préparation)
`OemSettingsIntents` : candidats publics par `SettingsKind`, résolus par
`PackageManager` sur l'appareil réel avant toute offre ; non résolu =
entrée masquée, aucun composant inventé, launcher/réglages OEM préservés.

| Kind | Candidats publics (ordre) | Limite |
|---|---|---|
| SYSTEM | `ACTION_SETTINGS` | — |
| DISPLAY | `ACTION_DISPLAY_SETTINGS`, `ACTION_SETTINGS` | — |
| SOUND | `ACTION_SOUND_SETTINGS`, `ACTION_SETTINGS` | — |
| SOURCES | `TvInputManager.ACTION_SETUP_INPUTS`, `ACTION_SETTINGS` | pas d'action publique « menu sources » standard |
| OEM_IMAGE | `ACTION_DISPLAY_SETTINGS` | réglage image = OEM, adaptateur vérifié requis |
| PROJECTION | `ACTION_CAST_SETTINGS`, `ACTION_SETTINGS` | cast ≠ projection HDMI |
| DEVELOPER | `ACTION_APPLICATION_DEVELOPMENT_SETTINGS`, `ACTION_SETTINGS` | — |

Registre `OemAdapterRegistry` : vide par conception. Un adaptateur
n'y entre qu'avec appareil exact, fingerprint de build et comportement
observé ; jusque-là le repli constructeur reste `UNKNOWN` partout.

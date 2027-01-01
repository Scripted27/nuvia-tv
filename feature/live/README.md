# feature:live — NUV-AMA-003 (Amande)

Accueil adaptatif et expérience multimédia, sur les contrats
`DeviceCapabilities` de `core:model` et l'ADR
`docs/adr/adaptive-devices.md`.

## Règles appliquées

- `DeviceCapabilities.showLive == false` : aucune rubrique Live,
  ni accueil ni réglages (cas MiBox). Inconnu n'affiche rien.
- Seules les entrées actionnables (aperçu disponible ou repli
  constructeur vérifié) apparaissent dans le sélecteur.
- Le focus ne démarre jamais une source ; OK explicite seulement.
- La session et la surface appartiennent à l'hôte/plateforme
  (NUV-NOI-005) : l'écran reçoit `LiveSessionState` et un slot
  vidéo `videoSlot` fournis par l'hôte, envoie des intentions.
- Fenêtre disparue (déconnexion, capacité retirée) : focus rendu
  à la carte de la source, ou signalé à l'appelant si la section
  entière a disparu. Jamais de focus perdu, jamais d'image figée
  présentée comme directe.

## Interfaces provisoires documentées

- `LiveSessionState` / `LiveUnavailableReason` : à aligner sur les
  états réels de NUV-NOI-005 quand ils seront livrés.
- `videoSlot: @Composable (LiveInput, Modifier) -> Unit` : en
  attendant `EngineMediaFrame` (NUV-PIS-004). Libellé et état sont
  sous la fenêtre, pas en surimpression : l'ordre Z au-dessus d'une
  surface TvView n'est pas garanti sans le cadre moteur.
- Aucun appel plateforme direct, aucun TIF, aucun ADB, aucun
  réseau, aucune persistance dans ce module.

## Intégration requise (architecte)

- Inclure `:feature:live` dans `settings.gradle.kts` et la CI
  d'intégration (job compilant les modules Compose).
- Composer `LiveSection` dans l'accueil via le slot `liveSection`
  de `HomeScreen`, brancher session et slot vidéo de l'hôte.
- Épingler le moteur au-delà de PR #6 pour `EngineDialog`
  (PIS-003) et `EngineMediaFrame` (PIS-004) quand arbitrés.

# feature:live — NUV-AMA-003 (couche interface)

Accueil adaptatif et expérience multimédia, sur les contrats
`DeviceCapabilities` de `core:model` et l'ADR
`docs/adr/adaptive-devices.md`.

## Références arbitrées

- Plateforme canonique : couche plateforme PR #7, prolongée par PR #10
  (capacités OEM, tête `f5706418120ded3a1db3d4e62c52275ebaf99a30`).
  PR #9 est une réserve comparative, sans fusion.
- Diagnostics/provisionnement : contrats contrats qualité PR #5 et PR #6,
  alignés dans `feature/settings`.
- Moteur épinglé `f1311d8` (NUV-AMA-004 lot B) :
  `EngineMediaFrame` consommé en variante slot Compose autour du
  `videoSlot` hôte.

## Règles appliquées

- `DeviceCapabilities.showLive == false` : aucune rubrique Live,
  ni accueil ni réglages (cas MiBox). Inconnu n'affiche rien.
- Seules les entrées actionnables apparaissent. L'hôte projette
  libellé réel et type fin dans `LiveSourceUi` (perdus par
  `LiveInput`) sans remplacer les faits du contrat commun.
- Focus et sélection ne démarrent jamais une source. Sélection
  pendant lecture = intention seule ; arrêt propre par l'hôte
  (Idle), puis démarrage explicite. Aucune session orpheline UI.
- Session/surface hôte/plateforme : événements, restrictions et
  refus typés projetés vers `LiveHostEvent`/`LiveTuneRefusal`,
  raisons fermées localisables, aucun texte brut. Seule
  `VideoAvailable` prouve la lecture ; contenu bloqué affiché,
  jamais contourné ; `ContentAllowed` revient en chargement.
- Focus : requesters stables par id, initial désarmé au premier
  focus et jamais réarmé par la liste, défilement première
  composition/restauration explicite/fenêtre disparue seulement,
  booléen `requestFocus()` respecté, Visible -> Hidden émet la
  restauration vers le voisin accueil. Jamais de focus perdu,
  jamais d'image figée présentée comme directe.
- Fenêtre : slot hôte `videoSlot` dans `EngineMediaFrame` 16:9
  non focalisable (`focusable=false`, `onActivate=null`,
  `requestInitialFocus=false`), libellé sous la fenêtre. Mapping
  pur `liveMediaFramePresentation()` : chargement syntonisation ->
  `LOADING`, tampon -> `BUFFERING` (spinner + message localisé),
  lecture -> `PRESENTING` (aucun overlay), pause sur entrée nommée
  -> `PAUSED` (badge, fenêtre conservée). Bloqué/déconnecté/
  erreur/indisponible/repos : fenêtre absente, jamais d'overlay
  opaque `ERROR`/`UNAVAILABLE`/`IDLE`, message unique hors fenêtre
  (raison fermée localisée conservée, aucun double message).
  `videoSurfaceKind` (défaut `COMPOSE`, ce que voit la feature)
  laisse l'hôte déclarer la surface réelle du slot.
- Aucun appel plateforme direct, TIF, ADB, réseau, persistance.

## Intégration requise (architecte)

- Inclure `:feature:live` dans `settings.gradle.kts` et la CI
  Compose complète ; composer `LiveSection` via le slot
  `liveSection`, projeter sources/session/slot depuis l'hôte.
- Épingler `EngineDialog` quand stabilisé ; `design:bridge` doit
  exposer la référence `f1311d8` (`EngineMediaFrame`,
  `EngineMediaState`, `EngineMediaSurfaceKind`,
  `EngineAspectRatio`).
- Hôte actuel (`app/LiveHost.kt`, hors périmètre) : il enveloppe
  déjà sa TvView dans un `EngineMediaFrame` variante AndroidView
  (`PRESENTING`/`LOADING`), désormais imbriqué dans le cadre
  feature. Pendant le chargement, deux spinners peuvent se
  superposer : à l'architecte/hôte de simplifier le cadre interne
  en surface seule (état porté par le cadre feature) et de déclarer
  `videoSurfaceKind` réel. Cycle de vie TvView inchangé côté hôte.
- Preuve MiBox négative et HDMI/DVB réelle après APK assemblé.

# feature:live — NUV-AMA-003 (Amande)

Accueil adaptatif et expérience multimédia, sur les contrats
`DeviceCapabilities` de `core:model` et l'ADR
`docs/adr/adaptive-devices.md`.

## Références arbitrées

- Plateforme canonique : Noisette PR #7, prolongée par PR #10
  (capacités OEM, tête `f5706418120ded3a1db3d4e62c52275ebaf99a30`).
  PR #9 est une réserve comparative, sans fusion.
- Diagnostics/provisionnement : contrats Lumo PR #5 et PR #6,
  alignés dans `feature/settings`.
- Moteur épinglé PR #6 `2bede668` : `EngineDialog` et
  `EngineMediaFrame` absents. Aucun cadre vidéo concurrent ;
  `EngineMediaFrame` seulement dans son API réelle stabilisée.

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
- Fenêtre : slot hôte `videoSlot`, libellé/état sous la fenêtre,
  pas en surimpression non garantie au-dessus de la surface.
- Aucun appel plateforme direct, TIF, ADB, réseau, persistance.

## Intégration requise (architecte)

- Inclure `:feature:live` dans `settings.gradle.kts` et la CI
  Compose complète ; composer `LiveSection` via le slot
  `liveSection`, projeter sources/session/slot depuis l'hôte.
- Épingler `EngineDialog`/`EngineMediaFrame` quand stabilisés.
- Preuve MiBox négative et HDMI/DVB réelle après APK assemblé.

# NUV-NOI-009 — Orchestration dynamique des capacités

Source de vérité unique : la matrice PR11/12 (`oemCapabilityMatrix`,
`OemCapabilityState`, diffs `diffCapabilityStates`). Aucune matrice
concurrente, aucun contrat commun modifié, aucune permission
supplémentaire. `CapabilityOrchestrator` décide quand re-sonder et
comment appliquer ; il n'invente ni capacité, ni octroi, ni absence.

## Événements et sources de vérité

| Déclencheur | Source publique | Fréquence |
|---|---|---|
| STARTUP | premier collect du flux / création hôte | 1× |
| HOME_RETURN | `onResume` activité hôte (aucun broadcast public fiable) | chaque retour |
| SETTINGS_RETURN | `onResume` après intent réglages | chaque retour |
| ROLE_CHANGED | résultat demande de rôle / re-lecture RoleManager au retour | chaque retour |
| PACKAGE_INSTALLED/REMOVED/CHANGED | broadcasts `PACKAGE_*` schéma `package` | événement |
| DEVICE_SLEEP / DEVICE_WAKE | `SCREEN_OFF` / `SCREEN_ON` | événement |
| PERIPHERAL_CONNECTED/DISCONNECTED | `InputDeviceListener`, USB attach/detach | événement |
| SOURCE_CONNECTED/DISCONNECTED | callbacks TvInput (NOI-005) via `markSourceConnected/Disconnected` | événement |
| MANUAL | appel explicite (diagnostic Lumo) | à la demande |

Pas de polling dans l'orchestrateur : re-sonde uniquement sur
événement. Les rafales sont conflées côté flux Android ; la garde de
génération écarte tout résultat de sonde périmé (concurrence testée).

## Règles d'application

- **Révocation** : disparaît de l'ensemble effectif dans le snapshot
  même qui l'observe ; aucun octroi mis en cache.
- **Source déconnectée** : jamais restaurée par une sonde seule,
  même si l'inventaire la montre encore ; seule une reconnexion
  explicite (`markSourceConnected`) lève la marque.
- **Apparition** : nouvelle capacité/octroi/périphérique visible au
  snapshot suivant, sans réinstallation.
- **Erreur temporaire** : derniers états autoritatifs conservés,
  snapshot `STALE_PROBE_ERROR`, zéro changement rapporté — jamais
  une fausse absence, jamais un inventaire vide. Avant tout succès :
  `NO_AUTHORITATIVE_SNAPSHOT`, explicitement non autoritatif.
- **Stabilité Amande** : états triés par id, copies immuables,
  séquence monotone, `uiRows` dans le même ordre.
- **Lumo** : `authorizationChanges` = changements hors lignes NONE
  (octroi/refus/révocation) pour le provisionnement.
- **Pistache** : consomme `effectiveIds` du snapshot, ne re-sonde
  jamais depuis le rendu ; surface vidéo inchangée (NOI-005/006).

## Limites

- HOME/rôle/réglages : pas de broadcast public — vérité = cycle de
  vie de l'hôte, à brancher par Amande/assemblage.
- Révocation pendant le sommeil : observée au réveil/retour HOME,
  pas pendant (aucun processus garanti éveillé).
- USB : broadcasts système, aucun accès périphérique demandé.
- Preuve boîtier (rafale réelle, veille/réveil MiBox) : sous
  NUV-NOI-004 après assemblage, rien annoncé sans mesure.

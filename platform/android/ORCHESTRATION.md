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
| MANUAL | appel explicite (diagnostic contrats qualité) | à la demande |

Pas de polling dans l'orchestrateur : re-sonde uniquement sur
événement. Les rafales sont conflées côté flux Android ; les sondes sont
sérialisées, jamais concurrentes (concurrence testée).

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
- **Stabilité couche interface** : états triés par id, copies immuables,
  séquence monotone, `uiRows` dans le même ordre.
- **contrats qualité** : `authorizationChanges` = changements hors lignes NONE
  (octroi/refus/révocation) pour le provisionnement.
- **moteur UI** : consomme `usableEffectiveIds`/`effectiveIds` (frais
  seulement) du snapshot, ne re-sonde
  jamais depuis le rendu ; surface vidéo inchangée (NOI-005/006).

## Limites

- HOME/rôle/réglages : pas de broadcast public — vérité = cycle de
  vie de l'hôte, à brancher par couche interface/assemblage.
- Révocation pendant le sommeil : observée au réveil/retour HOME,
  pas pendant (aucun processus garanti éveillé).
- USB : broadcasts système, aucun accès périphérique demandé.
- Preuve boîtier (rafale réelle, veille/réveil MiBox) : sous
  NUV-NOI-004 après assemblage, rien annoncé sans mesure.

## Correctifs de robustesse

- **Dernier état connu ≠ autorisation utilisable** : un snapshot
  `STALE_PROBE_ERROR` expose `lastKnownStates` /
  `lastKnownEffectiveIds` pour l'affichage seulement ;
  `usableEffectiveIds` (et son alias `effectiveIds`) est vide hors
  snapshot `FRESH`. Aucune action sensible depuis un état périmé :
  revérifier à l'usage avec `verifySensitive(id)`, qui re-sonde
  (sérialisé) et n'autorise que sur octroi frais d'une ligne non-NONE.
- **Déconnexions par identifiant stable de source** : la marque porte
  l'id exact de la source (ex. id TvInput HDMI1, distinct de HDMI2) ;
  seule cette source est dégradée, la marque survit à un échec de
  sonde et n'est levée que par `markSourceConnected(même id)`.
- **Sondes sérialisées** : un seul cycle sonde+application à la fois
  (`ReentrantLock`), les déclencheurs concurrents font la queue,
  aucune boucle de sondes concurrentes.
- **Libération receivers/listeners** : chaque enregistrement est
  suivi séparément ; si un enregistrement échoue partiellement,
  ce qui a réussi est libéré puis l'échec se propage ; `awaitClose`
  libère chacun indépendamment.
- **Annulations** : `CancellationException` de sonde ou du collecteur
  se propage, jamais convertie en snapshot périmé.
- **Thread graphique** : les sondes coûteuses tournent sur
  `Dispatchers.Default` dans `observeOrchestratedCapabilities`,
  jamais sur le thread principal/graphique.

## Exemple de raccordement au cycle de vie de l'hôte

```kotlin
class HostActivity : ComponentActivity() {
    private val orchestrator = CapabilityOrchestrator { previous ->
        AndroidOemIntegration(this).capabilityStates(previous)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // STARTUP + broadcasts/périphériques, sondes hors
                // thread graphique, receivers libérés à l'arrêt.
                observeOrchestratedCapabilities(
                    AndroidOemIntegration(this@HostActivity), orchestrator,
                ).collect { snapshot ->
                    render(snapshot.uiRows, snapshot.lastKnownEffectiveIds)
                    // Ne jamais agir depuis un snapshot périmé :
                    // snapshot.usableEffectiveIds est vide hors FRESH.
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // HOME/réglages/rôle : vérité = cycle de vie hôte.
        lifecycleScope.launch(Dispatchers.Default) {
            orchestrator.refresh(CapabilityTrigger.HOME_RETURN)
        }
    }

    // Avant toute action sensible, revérifier à l'usage :
    fun onSensitiveAction() {
        lifecycleScope.launch(Dispatchers.Default) {
            if (orchestrator.verifySensitive("usage.stats")) {
                // octroi frais confirmé, action autorisée
            }
        }
    }
}
```

## Fiabilisation NUV-NOI-010

- **Propagation manuelle** : chaque `refresh()` — broadcast, cycle de
  vie, `MANUAL`, `verifySensitive` — publie sur
  `CapabilityOrchestrator.snapshots` (StateFlow) ; le flux Android
  relaie ce flux, donc un rafraîchissement manuel de l'hôte atteint
  les collecteurs sans attendre un broadcast.
- **Marques de déconnexion** : l'id marqué est l'id TvInput réel
  (ex. `com.oem.tv/.HdmiInputService/HW5`), porté par chaque
  snapshot (`disconnectedSourceIds`, y compris périmé) ; l'hôte
  dégrade exactement cette entrée via
  `applyDisconnectedSourceMarks` (HDMI2 intact), et les lignes
  dynamiques `source:<tvInputId>` sont dégradées de même.
- **Erreurs de sonde** : manifeste illisible, permission illisible,
  accès spécial illisible, réglage notifications inaccessible :
  `UNKNOWN`, jamais `NOT_DECLARED`/`DENIED`. Rôle disponible ≠ rôle
  détenu (`GRANTED` seulement si détenu). `canRequestPackageInstalls`
  gardé API 26+ et déclaration `REQUEST_INSTALL_PACKAGES` :
  API 24/25 `UNAVAILABLE`, non déclarée `NOT_DECLARED`.

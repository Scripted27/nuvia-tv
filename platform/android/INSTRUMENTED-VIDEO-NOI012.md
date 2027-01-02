# NUV-NOI-012 — fiabilisation instrumentée, cycle vidéo, vérification des preuves

Base : `integration/android-foundation`
`5e609504d106867e820e1ce2e6e9d7fce2705189` (NOI-011 intégré).
Branche dédiée, PR brouillon, périmètre `platform/android/**`
uniquement. Aucune MiBox touchée, aucune désinstallation, aucune
modification du HOME : l'APK graphique reste de signature
incompatible avec l'APK A installé.

## Lot A — réconciliation 120 locaux / 112 plateforme XML

Comptage source à la base `5e60950`, par classe, environnement et
commande. Les XML de `:platform:android:testDebugUnitTest` ne
contiennent que `src/test` ; `src/androidTest` ne tourne que via
`:platform:android:connectedDebugAndroidTest` (émulateur TV CI ou
appareil), jamais dans les XML unitaires.

| Classe | Env. | Tests |
|---|---|---:|
| DeviceCapabilityAdapterTest | JVM unitaire | 4 |
| PlatformLogicTest + LauncherAppAdapterTest + RefreshGateTest | JVM unitaire | 14 |
| PreferencesRepositoryTest + FavouriteIdentityPruneTest + StaleRefreshApplyTest | JVM unitaire | 6 |
| AdvancedCapabilitiesTest | JVM unitaire | 7 |
| AndroidHardeningTest | JVM unitaire | 9 |
| ApiCompatibility011Test | JVM unitaire | 12 |
| CapabilityOrchestratorTest | JVM unitaire | 11 |
| CompatibilityMatrixTest | JVM unitaire | 6 |
| OemIntegrationTest | JVM unitaire | 20 |
| OemSelectionRegistryTest | JVM unitaire | 6 |
| RawTvInputTest | JVM unitaire | 8 |
| TvInputLogicTest | JVM unitaire | 9 |
| **Total XML plateforme** | | **112** |
| AndroidPlatformInstrumentedTest | instrumenté | 8 |
| RobustnessInstrumentedTest | instrumenté | 5 |
| TvInputInstrumentedTest | instrumenté | 3 → 5 (NOI-012) |
| OemIntegrationInstrumentedTest | instrumenté | 3 |
| **Total instrumenté plateforme** | | **19 → 21** |

L'écart 120 − 112 = 8 correspond exactement à une classe de 8
tests hors XML unitaire (`AndroidPlatformInstrumentedTest`,
instrumentée). Sans le journal local d'origine, l'attribution
exacte des 120 ne peut pas être prouvée rétroactivement ; ce qui
est prouvé : 112 = somme des classes `src/test` ci-dessus, et
aucun test unitaire n'est perdu entre le comptage source et le
XML. Les comptes à annoncer désormais : unitaires plateforme
112 + 6 nouveaux NOI-012 = **118 attendus en XML** ;
instrumentés plateforme **21 attendus en connectedDebugAndroidTest**.

Preuve locale de cette passe (kotlinc 2.5.0 / JDK 17, android.jar
API 36) : sous-ensemble sans DataStore compilé et exécuté,
**98/98 verts** (11 classes : DeviceCapabilityAdapter 4,
AdvancedCapabilities 7, AndroidHardening 9, ApiCompatibility011
12, CapabilityOrchestrator 11, CompatibilityMatrix 6,
OemIntegration 20, OemSelectionRegistry 6, RawTvInput 8,
TvInputLogic 9, TvViewCycle012 6). Exclus du sous-ensemble local
faute d'artefacts DataStore sur la machine : PlatformLogic (14)
et PreferencesRepository (6) — 98 − 6 + 14 + 6 = 112, la
réconciliation tient. `TvInputInstrumentedTest` compilé
localement contre androidx.test ; exécution instrumentée = CI
émulateur TV de l'intégration, pas cette machine (pas de KVM).

## Lot B — cycle vidéo TvView

Corrections (machine pure + session) :

- Pause/reprise/libération répétées : pause réaffirme silence +
  surface masquée ; reprise déjà en lecture = aucun re-tune,
  aucun reset ; libération inconditionnelle et idempotente —
  même après un refus qui a écrasé l'état visible, l'état final
  est `Released`, `currentInputId = null`, callback détaché,
  volume 0, surface masquée, aucune session résiduelle.
- Un refus de syntonisation ne détruit plus une session en
  cours : tenter HDMI2 déconnecté pendant qu'HDMI1 joue laisse
  HDMI1 en `VideoAvailable` et ses événements acceptés.
- Changement rapide HDMI1 → HDMI2 → HDMI1 : les callbacks sont
  gardés par génération de syntonisation ; un événement tardif
  du même id TvInput émis par un callback d'ancienne génération
  (vidéo disponible ou déconnexion) est rejeté, seul le callback
  de la génération courante confirme ou dégrade la session.
- Déconnexion pendant pause : marque par id exact, reprise
  refusée `NOT_CONNECTED`, reconnexion d'un autre id ne débloque
  rien, reconnexion du même id débloque sans redémarrer seule.
- Blocage de contenu pendant pause : enregistré
  (`contentBlockedInputId`), reprise refusée `CONTENT_BLOCKED`
  (nouveau refus typé) — jamais de volume restauré dans un
  contenu bloqué ; `ContentAllowed` pendant pause débloque sans
  redémarrer la vidéo.
- Visibilité : pause/libération/déconnexion/blocage masquent la
  surface ; syntonisation la réaffiche ; réinscription du
  callback à chaque syntonisation, détachement à la libération.
- Tests : `TvViewCycle012Test` (6, JVM) + 2 instrumentés
  (cycle de session réel sans source, collecte découverte).

Preuve positive vidéo (vraies transitions HDMI) : toujours sous
NOI-004 phase 2 sur TV avec entrées physiques ; la MiBox n'a pas
de source TvInput et son APK A est de signature incompatible.

## Lot C — service TIF retrouvé

Avant : collecte ouverte sur service absent = `Unsupported`
définitif jusqu'à recollecte ; échec d'enregistrement du callback
= flux vivant mais mort ; snapshot initial avant enregistrement
(fenêtre de perte d'événement) ; lookup de service qui lève
confondu avec service absent.

Après :

- Collecte ouverte : sondage toutes les 2 s tant que le service
  est absent, en échec ou refuse l'enregistrement ; dès qu'il
  apparaît, enregistrement puis snapshot, sans redémarrer la
  collecte. Les états d'attente dédupliqués ne spamment pas le
  collecteur ; annulation = arrêt du sondage + désinscription
  exactement une fois.
- Redémarrage de collecte : inchangé et toujours valide
  (gestionnaire jamais mis en cache).
- Enregistrement du callback avant le premier snapshot : aucun
  changement perdu entre snapshot et enregistrement.
- Service absent = `Unsupported` ; lookup qui lève =
  `Unavailable` avec raison — un échec transitoire TIF n'est
  plus rapporté comme « pas de Live sur cet appareil ».

## Lot D — 13 scénarios et coordination

Les 13 scénarios NOI-004 phase 2 (protocoles NOI-011 lot C)
restent prêts et inchangés ; porte d'entrée inchangée : APK de
signature compatible vérifié (SHA source, CI tête exacte,
SHA-256, taille, version, certificat) avant toute installation,
arrêt sur signature incompatible, aucune désinstallation de
contournement, aucune modification du HOME, annonce MiBox avec
accusés avant prise.

- contrats qualité (diagnostics/autorisations) : nouveau refus typé
  `CONTENT_BLOCKED` et marque `contentBlockedInputId` à
  journaliser comme blocage, pas comme refus utilisateur ;
  comptes de tests à annoncer 118 unitaires / 21 instrumentés
  plateforme ; APK B et continuité de signature restent sa porte.
- couche interface (interface) : un refus de syntonisation ne remplace
  plus l'état d'une session en cours (l'UI garde la source
  affichée) ; reprise refusée `CONTENT_BLOCKED`/`NOT_CONNECTED`
  = rester sur l'état pause avec raison typée ; disparition de
  source inchangée (marque par id TvInput réel).
- moteur UI (moteur premium) : aucun changement de contrat
  d'affichage ; surface masquée/silencieuse garantie sur
  pause, déconnexion, blocage et libération, y compris
  répétés ; mesures moteur toujours via protocoles NOI-011
  lot C sur APK graphique compatible.

## Limites restantes

- Exécution instrumentée et compilation Android complète :
  CI intégration (émulateur TV API 36) sur tête assemblée.
- Transitions vidéo positives et repli Android 14 sur matériel
  réel : NOI-004 phase 2, après APK compatible.
- Aucun adaptateur OEM vérifié ; registre vide par défaut.
- `REQUEST_INSTALL_PACKAGES` toujours non déclarée : décision
  architecte/propriétaire.

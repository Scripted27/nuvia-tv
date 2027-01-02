# NUV-NOI-005 — détection matérielle et sources physiques (couche plateforme)

Base : `architecture/adaptive-device-capabilities` tête `5f6f1c0`.
Implémentation dans le module existant `platform:android`, package
`io.nuvia.tv.platform.tvinput` : un nouveau module `platform:tvinput`
exigerait le câblage Gradle racine, réservé à l'architecte. Aucun contrat
`core:model` modifié, aucune permission déclarée, aucune fusion.

## Contenu
- `AndroidTvInputDiscovery` : découverte TIF publique
  (`TvInputManager.getTvInputList()`), inventaire `TvInputInfo`
  (id, label, type brut, parent, package du service, passthrough, caché,
  état de connexion, nombre de tuners).
- Classification : HDMI, VGA, DVI, DisplayPort, component, composite,
  S-Video, SCART, tuner, autre. Un tuner ne prouve ni DVB ni TNT :
  `TunerStandardHint` ne nomme un standard que sur indice textuel
  explicite (label/extras), sinon `UNKNOWN`.
- Quatre états distincts, jamais confondus : présence de l'entrée,
  connexion (`CONNECTED/STANDBY/DISCONNECTED/UNKNOWN`), éligibilité à la
  prévisualisation, vidéo effective. La découverte ne confirme jamais la
  vidéo (`videoConfirmed=false`) ; seul `TvView.onVideoAvailable` le fait.
- Résultat typé : `Unsupported` (pas de service TIF, cas box de streaming),
  `Unavailable` (requête refusée/échouée — inconnu ≠ non supporté),
  `Ready(inputs)`. Conversion vers `DeviceCapabilities`/`LiveInput` sans
  toucher aux contrats ; `manufacturerFallback` reste `UNKNOWN` tant
  qu'aucun adaptateur OEM n'est vérifié sur matériel.
- Callbacks : `changes()` émet un instantané initial puis un instantané
  frais sur ajout/retrait/mise à jour/changement d'état/info, et
  désinscrit le callback à l'arrêt de la collecte.
- `PassthroughTvViewSession` : prototype TvView pour entrées passthrough
  compatibles uniquement (refus typés : non-passthrough, caché, non
  connecté, non éligible, session libérée). Cycle de vie : `pause()`
  silence + gel, `release()` silence + `reset()` quand l'accueil est
  masqué, `resume()` re-syntonise la dernière entrée.
- Restrictions : raisons `VIDEO_UNAVAILABLE_*` classées, CAS/HDCP/DRM
  rapportés en `PROTECTED_CAS`, jamais contournés. Contenu bloqué par
  contrôle parental rapporté, jamais forcé.

## Permissions réellement nécessaires
Aucune pour ce périmètre : lister les entrées TIF et syntoniser une
entrée passthrough via les API publiques ne demandent aucune permission
déclarée par ce module, et le manifest n'en ajoute aucune. Non demandées
et non approuvées ici : toute permission privilégiée/signature, l'accès
aux chaînes d'un tuner, l'enregistrement, le contournement CAS/HDCP/DRM.
Si un accès tuner devient un objectif, c'est une décision architecte et
propriétaire séparée, avec preuve sur matériel.

## Cas négatif MiBox
Box sans entrée physique exploitable : `Ready(empty)`, `Unsupported` ou
aucun candidat connecté ⇒ `showLive=false`, aucune navigation Live,
aucune source inventée. Tests JVM du cas négatif et test instrumenté
conditionnel (non codé en dur par modèle) : l'exécution sur MiBox reste
une preuve NUV-NOI-004 après assemblage de l'APK.

## Coordination surface vidéo
- moteur UI (moteur générique) : emplacement vidéo, focus, état
  indisponible et badge source ; aucune logique TIF/OEM dans le moteur.
- couche interface (interface) : consomme `DeviceCapabilities.showLive` et les
  `PhysicalInput` candidats ; la vue fournie par l'hôte est
  `PassthroughTvViewSession.view`, les événements `TvViewEvent`
  pilotent l'état affiché. Aucun appel plateforme direct depuis l'UI.
- couche plateforme : découverte, callbacks, session TvView, preuves matériel.

## NUV-NOI-006 — préparation (inventaire, pas d'adaptateur vérifié)
`OemSettingsIntents` inventorie et résout en direct les intents publics :
sources (`ACTION_SETUP_INPUTS`), système, affichage, son, projection
(`ACTION_CAST_SETTINGS`), développeur. Il n'existe pas d'action publique
standard pour le menu image OEM : les réglages d'affichage sont le seul
candidat public, à vérifier par constructeur. Aucun package/activité OEM
n'est codé en dur ni lancé ; chaque candidat porte
`requiresHardwareVerification=true`. Le launcher, l'application TV et
les réglages OEM sont préservés. Un adaptateur ne devient
`manufacturerFallback=AVAILABLE` qu'après vérification sur l'appareil et
le build exacts, avec SHA et résultat consignés.

## Limites dites telles quelles
- Tuner DVB/TNT : présence détectée, réception non prouvée ; la
  syntonisation de chaînes et l'EPG sont hors périmètre.
- Fallback constructeur : inventorié, non vérifié, jamais annoncé.
- Preuves matériel (TV HDMI, TV DVB, projecteur, Fire TV) : à exécuter
  par classe d'appareil, aucune affirmation sans test réel.

## Complétion (lots 4-5)
`RawTvInput` sépare les faits TIF bruts de toute interprétation : la
classification, l'éligibilité, le hint tuner (séparé du kind, jamais
inventé) et le cycle de vie TvView sont purs et testés sans Android.
`PassthroughTvViewSession` expose `state: StateFlow<TvViewState>` et
conserve les refus typés ; `Unsupported`/`Unavailable`/`Ready` restent
distincts et une erreur n'est jamais un catalogue vide.

## Fiabilisation NUV-NOI-010

- `TvView.setVideoFrozen` n'existe qu'à partir d'API 36 (vérifié sur
  android.jar 34/35/36) : gardé par `videoFreezeMode(sdk)`, repli
  silence + surface masquée sous API 36 (MiBox API 34, minSdk 24),
  restauré à la syntonisation/reprise. Aucun appel API 36 atteignable
  sur appareil plus ancien.
- Échec de la requête `isHidden` : `isHiddenKnown=false`, éligibilité
  `UNKNOWN`, jamais candidat — visible n'est pas prouvé.
- Déconnexions par id TvInput réel via
  `applyDisconnectedSourceMarks` : seule l'entrée exacte est dégradée.

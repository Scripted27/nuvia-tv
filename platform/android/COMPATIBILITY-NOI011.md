# NUV-NOI-011 — compatibilité Android étendue et fiabilisation matérielle

Base : `integration/android-foundation` `4d856716a4aa707ceaec0d181c22e9d85d7469bb`.
Branche dédiée, PR brouillon, périmètre `platform/android/**` uniquement.
Aucune désinstallation, aucune modification du HOME, aucun seuil arbitraire :
les mesures sont rapportées, les limites éventuelles sont un arbitrage
du propriétaire avec chiffres.

## Lot A — compatibilité API 24 / 26 / 34 / 36

Audit des appels Android du module contre `api-versions.xml` du SDK 36 :
les seuls appels postérieurs à minSdk 24 sont gardés par niveau d'API
(`canRequestPackageInstalls` 26, RoleManager 29, `canScheduleExactAlarms`
31, surcharges `*Flags` 33, `setVideoFrozen` 36). Corrections de cette passe :

- Portes API pures (`ApiCompatibility.kt`) : une permission introduite
  après minSdk (`POST_NOTIFICATIONS` 33, `BLUETOOTH_CONNECT` 31,
  `REQUEST_INSTALL_PACKAGES` 26) classe `UNAVAILABLE` sur les anciens
  Android, jamais `DENIED`/`NOT_REQUESTED` — l'utilisateur ne peut pas
  accorder ce que la plateforme n'a pas encore.
- RoleManager avant API 29 : `UNAVAILABLE` (la surface n'existe pas),
  remplace le `UNKNOWN` de NOI-010 ; disponible ≠ détenu inchangé.
- Alarme exacte : libre avant API 31 (`GRANTED` sans déclaration),
  déclaration + interrupteur système ensuite, `NOT_DECLARED` si non
  déclarée, `REVOKED` si l'interrupteur accordé est retiré.
- Refus / révocation / perte distingués par `grantTransitionKind` :
  accordé→refusé = révocation, accordé→indisponible = perte,
  accordé→illisible = `UNKNOWN`, jamais montré comme révocation.
- Sondes durcies : échec `hasSystemFeature` = inconnu
  (`featureProbeKnown=false`), échec service TvInput = inconnu (jamais
  « box sans Live »), étiquette d'application illisible isolée (le
  catalogue entier ne tombe plus), lancement distinguant disparu /
  refusé / illisible, annulation DataStore propagée (jamais lue comme
  cache vide), surcharges `*Flags` API 33 utilisées quand présentes.

Replis vérifiés par tests JVM purs aux niveaux 24, 26, 34 et 36.
Preuve sur matériel ancien (API 24/26 réel) : non exécutée, aucun
appareil de ce niveau disponible ; rien n'est annoncé sans mesure.

## Lot B — sources physiques

- Déconnexion pendant la prévisualisation : état `Disconnected`,
  surface silencieuse et masquée immédiatement, l'audio ne survit
  jamais à sa source. Idem échec de connexion et contenu bloqué.
- Reconnexion par identifiant stable : `onSourceReconnected` ne
  re-syntonise que le même id TvInput, fraîchement éligible, session
  ni en pause ni libérée. HDMI2 qui revient ne relance jamais HDMI1.
- Déconnexion pendant une pause : la reprise refuse `NOT_CONNECTED`
  au lieu de re-syntoniser un instantané périmé.
- Changement rapide de source : la session précédente est libérée
  (volume 0 + `reset`) avant la syntonisation suivante ; les
  événements tardifs de l'ancienne source ne confirment jamais la
  nouvelle ; génération de syntonisation monotone pour le diagnostic.
- Libération effective : `release()` idempotent, volume 0, `reset`,
  callback détaché ; pause après libération sans effet ; une
  reconnexion ne redémarre jamais une session libérée.
- Service TIF indisponible : le gestionnaire est re-sondé à chaque
  usage (jamais mis en cache), l'échec d'enregistrement du callback
  rapporte `Unavailable` sans tuer le flux, recollecter récupère.
- Repli vidéo Android 14 (MiBox API 34) : pause = silence + surface
  masquée, restaurée à la syntonisation ; `setVideoFrozen` (API 36)
  reste inatteignable sous API 36.

Preuve boîtier du repli et des transitions réelles : sous NUV-NOI-004
phase 2, après APK compatible ; la MiBox n'a pas de source TvInput
(cas négatif déjà mesuré), les transitions positives exigent une TV
avec entrées physiques.

## Lot C — protocoles de mesures du launcher graphique

Chaque passe note : date/heure Europe/Paris, SHA source, CI tête
exacte, SHA-256 et taille de l'APK, package/versionCode/versionName,
empreinte du certificat, modèle, fingerprint, Android/API,
résolution physique/override, densité, rôle HOME avant/après,
commandes exactes, captures, logcat borné. Aucun seuil : valeurs
brutes, médianes et toutes les répétitions rapportées.

1. Froid : `force-stop` puis `am start -W`, 5 répétitions.
   Baseline hôte technique (à ne pas confondre avec l'APK
   graphique) : 1 032 ms puis 553 ms.
2. Chaud : touche HOME puis relance `am start -W`, 5 répétitions.
   Baseline hôte : 105 ms.
3. Mémoire : `dumpsys meminfo io.nuvia.tv` après froid, navigation
   et rafale ; PSS/RSS en Ko. Baseline hôte : PSS 65 464 Ko,
   RSS 131 404 Ko.
4. Fluidité : `dumpsys gfxinfo io.nuvia.tv`, trames/jank tels quels,
   séquence D-pad fixe de 20 déplacements, focus photographié,
   déplacements perdus/doublés comptés.
5. Navigation intensive : 100 déplacements scriptés, bords, retour,
   appui long favori, restauration du focus.
6. Veille/réveil : 3 cycles, retour HOME, catalogue/favoris/focus
   avant-après, logcat FATAL/ANR.
7. Désinstallation de l'application sélectionnée : seulement une
   application de test désignée, jamais Nuvia ; catalogue, favoris
   et focus avant-après ; lancement de l'entrée disparue = résultat
   typé, pas de plantage.
8. Persistance après arrêt du processus : favoris/ordre/thème avant,
   `force-stop`, relance, comparaison valeur par valeur.
9. Pression mémoire : navigation + rafale HOME 10 cycles, meminfo
   avant/pendant/après, aucun seuil inventé.

### NUV-NOI-004 phase 2 — 13 scénarios prêts

Portes préalables, installation/remplacement selon signature réelle,
froid cache présent/absent, chaud, catalogue/favoris,
lancement/retour/focus, D-pad complet, HOME depuis application
tierce, désinstallation pendant navigation, catalogue inaccessible
sans élagage, rafale de rafraîchissements, cas négatif sources MiBox
sans Live inventée, réglages OEM résolus en direct, permissions
accordé/refusé/révoqué, A vers B seulement avec APK compatible
vérifié, veille/réveil + logcat.
L'APK graphique actuel a une signature incompatible avec l'APK A
installé sur la MiBox : arrêt avant installation, aucune
désinstallation de contournement, aucune modification du HOME.

## Lot D — coordination

- contrats qualité (diagnostics/autorisations) : `capabilitySnapshot` et
  `authorizationChanges` portent les transitions refus/révocation/
  perte distinguées ; `verifySensitive` re-sonde à l'usage ; états
  API-gatés `UNAVAILABLE` à ne pas confondre avec un refus dans les
  diagnostics ; APK B et continuité de signature restent sa porte.
- couche interface (interface) : `uiRows` et snapshots orchestrateur inchangés
  de forme ; disparition de source = marque par id TvInput réel
  (`disconnectedSourceIds`, `applyDisconnectedSourceMarks`),
  restauration du focus sur l'identité stable ; `onSourceReconnected`
  pour relancer la prévisualisation du même id seulement.
- moteur UI (moteur premium) : `effectiveIds` frais seulement, aucun
  re-sondage au rendu ; profils matériels de la matrice de
  compatibilité (NOI-008) inchangés ; mesures moteur à prendre avec
  les protocoles du lot C sur l'APK graphique assemblé.

## Limites restantes

- Compilation Android complète et tests instrumentés : assemblage
  architecte (la CI Core model ne compile pas le module Android).
- Transitions TvView positives et repli pause : preuve boîtier/TV
  sous NOI-004 phase 2, rien annoncé sans mesure.
- Aucun adaptateur OEM vérifié ; registre vide par défaut.
- `REQUEST_INSTALL_PACKAGES` toujours non déclarée : décision
  architecte/propriétaire.

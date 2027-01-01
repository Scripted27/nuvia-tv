# Plan maître Nuvia TV
Statut au 2027-01-01 : socle intégré 850a323eac567c91c1e6d11e3cfbb2a984bdb823, CI 53194803684 réussie sur émulateur, validation physique incomplète. Package io.nuvia.tv. Moteur intégré f1311d816b17f75cf6076834f74ef8c013d83534 (PIS-005). Candidat PIS-007 a00b4c9d648988e0e1fa29cc46951eebcbbbcd2e, CI 53201624576 réussie, non intégré. Voir la section de coordination ci-dessous.
## Architecture
Kotlin, Compose, JDK 17 à vérifier contre la toolchain du moteur, Gradle Kotlin DSL, catalogue de versions, StateFlow, DataStore, injection manuelle. Modules : app (composition), core:model (Kotlin pur), platform:android (API système), design:bridge (seul accès engine-core/engine-ui), feature:home, feature:apps, feature:settings. Ne créer des modules supplémentaires que si justifiés. Dépendances orientées vers core:model; aucune dépendance inverse du moteur. SDK min 24 proposé en cohérence avec les démos, à valider. Ne pas figer des versions Gradle/AGP non résolues.
## Lots et propriétaires (rôles à attribuer)
| Lot | Fichiers réservés | Livrable et validation |
|---|---|---|
| M0 intégrateur | settings.gradle.kts, build.gradle.kts, gradle/libs.versions.toml, gradle/wrapper/*, .gitignore | matrice toolchain vérifiée, wrapper et checksum, build reproductible; pin SHA moteur via composite build local puis publication Maven si autorisée |
| M1 moteur | design/bridge/**, docs/engine-contract.md | inventorier API publiques, tokens, focus, effets, images, capacités; supprimer audit historique cassé dans PR séparée du moteur; tests de frontière |
| M2 plateforme | platform/android/** | catalogue via MAIN/LEANBACK_LAUNCHER, visibilité ciblée, changements packages, lancement explicite, erreurs, profil utilisateur courant, retour launcher |
| M3 interface | feature/home/**, feature/apps/** | écran utilisant composants réels du moteur, listes paresseuses, clés stables, restauration focus, états vide/erreur, D-pad et retour |
| M4 préférences | feature/settings/** | DataStore, migration, favoris, ordre, thème, sélection physique et diagnostic via contrats moteur, réglages accessibles D-pad |
| M5 hôte | app/** | manifest HOME/DEFAULT et LEANBACK_LAUNCHER, activité, composition DI, démarrage hors ligne, cycle de vie, choix launcher via système, fallback si OEM interdit |
| M6 qualité | .github/workflows/**, benchmark/**, tools/**, docs/evidence/** | tests JVM, lint, assembleDebug, instrumentation TV, scénarios ADB, mesures réelles et traces; CI sans dépenses |
| M7 intégration | core/model/**, docs/adr/** | contrats, revue transversale, résolution conflits, validation des PR, aucune fusion sans accord |
## Ordre
M0 et M1 d'abord, M2/M4/M6 peuvent préparer leurs contrats et tests en parallèle. M3 et M5 consomment les contrats validés. M7 intègre sur branche dédiée après revue. Ne pas bloquer l'interface sur le réseau ni sur une découverte de capacités.
## Contrats
Identité application = package + activité (profil courant seulement au MVP). Catalogue et lancement séparés. Les erreurs sont explicites, jamais assimilées à un catalogue vide. Le moteur possède tokens, effets, focus et politique de capacités; le launcher possède données, actions et persistance. Ne pas créer un second moteur. Les contrats core:model existants sont utilisés par le socle ; toute évolution exige revue et tests.
## Capacités et sécurité
BOX sans source physique exploitable : Live absent ; le type commercial du matériel ne décide pas à lui seul. TV/projecteur : Live seulement si source réellement exploitable selon moteur et plateforme. Ne pas inventer HDMI/CEC, contrôle volume, accès TNT, recommandations ou permissions. Aucun accès privilégié, service d'accessibilité, QUERY_ALL_PACKAGES ou réseau par défaut sans justification et revue. Pas de télémétrie par défaut. Ne pas forcer le launcher par ADB sur appareil utilisateur.
## Performance
Mesurer démarrage froid/chaud, frame timing, jank, PSS/RSS, taille APK, cache et stabilité sur émulateur et box réelle 1,5 Go si disponible. Consigner SHA, appareil, API, résolution, renderer, scénario, répétitions et données brutes. Pas de seuil arbitraire avant baseline. Images dimensionnées, cache borné par profil mesuré, annulation des chargements hors écran, repli opaque si flou non adapté. Aucun I/O lourd sur thread UI.
## Validation
Tests catalogue vide, désinstallation pendant sélection, application inaccessible, reprise après process death, D-pad quatre directions, retour, focus stable après réorganisation, changement thème, mode hors ligne, faible mémoire, capacités inconnues et changement topologie. Tester 720p/1080p/4K selon matériel disponible, sans prétendre avoir testé les appareils absents. Tester HOME sur appareils autorisés et documenter restrictions OEM.
## Handoff obligatoire
Chaque PR indique SHA base et moteur, fichiers, contrats, commandes exécutées, résultats exacts, artefacts, limitations, licences tierces/NOTICE, risques, tâches restantes. Toute modification hors périmètre exige accord intégrateur. Pas de licence du nouveau dépôt choisie sans propriétaire; documenter autorisation d'utilisation du moteur propriétaire et notices applicables avant distribution.
## Définition de terminé
Build reproductible, tests verts réellement exécutés, parcours TV prouvés, aucune dépendance historique, revue de frontière, aucune régression connue non documentée. Pas de fusion automatique.

## Coordination V3.4 — décisions et portes de validation
- Pistache : PIS-007 PR design #11 corrige le scope Compose et teste l'annulation partagée. Qualification moteur candidate ; pas de refcount sans arbitrage. Intégrateur : épingler le SHA et vérifier le build hôte.
- Amande : AMA-005 PR TV #18 non intégrée, branche divergente (4 commits devant, 1 derrière). AMA-006 : traiter restauration de focus hors rangée et KeyUp perdu dans RenderProfileTile, puis preuves instrumentées. Revue 6586107257.
- Noisette : NOI-012 intégré au socle ; 13 scénarios physiques en attente. Lumo : LUM-007 déclaré en cours, unification LogcatPolicy, ExportPreview, ConsentPolicy ; refus package inconnu, taille UTF-8 filtrée, consentement couvrant opération, permission effective. Vérifier les appels réels et tests négatifs.
- Imad autorise A2/B2 si clé A irrécupérable ; Noisette/Lumo déclarent cette condition satisfaite. Relever données A avant remplacement, documenter pertes, signer A2/B2 avec même clé de validation distincte de production, B2 versionCode supérieur, vérifier SHA256 APK et certificat complet, taille, source et CI. A2 vers B2 ne prouve pas A vers B. Pas de reset MiBox, de clé privée dans Git/chat/logs, ni de publication officielle.
- Intégrateur : branche integration/architect-v34, revue et qualification moteur puis intégration AMA après corrections, CI et preuves. Aucun merge final ni modification main. Les mesures SwiftShader ne prouvent pas les performances physiques.

# Plan maître Nuvia TV
Statut : candidate technique 0.1.0-rc.1-tech / code 3, qualification sur branche dédiée, aucune distribution officielle. Package `io.nuvia.tv`. Le moteur de travail (non fusionné) est épinglé à `8b3859389a6080cbd9b0756c1849781b00ae44a4`. Voir [l'état d'assemblage](integration/assembly.md).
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

## Intégration et portes de validation

- Étapes moteur, politiques diagnostics/provisionnement, raccordement Android et interface : sources candidates reprises sur la branche INT-V34. Vérification CI sur la tête courante requise.
- Composition hôte : raccordement opérationnel des diagnostics, stockage du consentement, export sur geste et preuve de révocation restent à qualifier. Les mises à jour restent indisponibles sans canal vérifié.
- CI Android complète, tests par module et instrumentation TV exigés. Les mesures d'émulateur SwiftShader ne constituent pas une preuve de performance physique.
- Un seul produit intégré signé avec une clé durable de validation distincte de production. Aucun APK intermédiaire à installer. Vérifier SHA source, CI, artefact, SHA-256 APK final, certificat, taille, package, versions et permissions.
- Qualifier les 13 scénarios physiques seulement après levée explicite de la porte technique. La continuité de mise à jour sera testée sur une version suivante de même certificat et versionCode supérieur. L'ancienne signature incompatible ne peut pas être présentée comme une continuité historique.
- Aucune réinitialisation de matériel, aucune clé privée dans Git ou les journaux, aucune publication ni fusion finale sans décision du propriétaire.


## Candidat de finalisation (travaux isolés, 2027-01-02)

Les lots TV #41–#49 sont rapprochés par contenu sur une branche dédiée, sans fusion des PR sources. Le moteur de travail est épinglé à `8b3859389a6080cbd9b0756c1849781b00ae44a4` (Design #27). La vérification PGP reprend la politique #47 et les SHA-256 de #49 (810 empreintes au moment de ce rapprochement). Les deux nouveaux composants forcés de #49 doivent être contrôlés dans le graphe résolu : la présence d'un POM dans les métadonnées ne signifie pas livraison runtime. La qualification PGP, le lint, les rapports de couverture, CodeQL et l'émulation sur la tête exacte restent requis ; ne pas assimiler cette branche à un produit validé. La couverture ne peut être promue sans dépendances JaCoCo vérifiées et mesures réelles. Aucun APK n'est téléversé par le workflow Android de cette branche.

La version normale de travail utilise code 3 (les validations A/B historiques emploient 1/2). Aucun tag ni release existants observés le 2027-01-02. Le workflow de signature durable est réservé et n’est ni exécuté ni réépinglé dans ce lot ; sa référence historique devra être mise en cohérence par Imad avant autorisation. L’APK technique, même signé par une clé de test, ne remplace jamais l’APK de validation durable ou la preuve de continuité historique.

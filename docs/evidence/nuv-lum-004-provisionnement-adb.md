# NUV-LUM-004 — Étude et préparation du provisionnement ADB

Base proposée : socle initial 223cc65.
Branche proposée : feature/adb-provisioning-study. Périmètre :
docs/evidence/**, feature/provisioning/** en contrats seulement.
Aucune fusion, aucune dépense, aucun root, aucun shell distant
permanent, aucun contournement des protections Android, aucune
mesure inventée.

## État réel consulté

- Branche architecture/adaptive-device-capabilities à 5f6f1c0 :
  l'ADR adaptive-devices pose que l'APK standard reste intégralement
  utilisable, que l'ADB est facultatif, externe, consenti, minimal
  et réversible, qu'il faut vérifier les droits réels et non le seul
  réglage ADB_ENABLED, sans root, API cachée ni shell permanent, et
  qu'aucune permission privilégiée nouvelle n'est approuvée par
  l'ADR. Le handoff attribue ce lot à contrats qualité, en conception seulement,
  dépôt provisionneur séparé différé.

## Principe

Installation classique par défaut, toujours complète. Le
provisionnement est un outil externe facultatif, utilisé une fois,
avec appairage et consentement explicite de l'utilisateur sur
l'appareil, périmètre nommé droit par droit, durée bornée, session
courte fermée après usage, révocation et retour au mode classique
toujours disponibles sans perte de données. Nuvia TV ne contient ni
client ADB permanent, ni service en écoute, ni reconnexion
automatique.

## Parcours proposé

1. L'utilisateur choisit explicitement le provisionnement dans les
   réglages ; le mode classique reste proposé en premier.
2. Appairage : le système affiche un code, l'utilisateur le
   confirme sur l'appareil ; sans confirmation, rien ne se passe.
3. Consentement : liste exacte des droits demandés, justification
   en langage clair, durée, bouton de refus aussi visible que
   l'accord.
4. Accord externe droit par droit, puis vérification réelle sur
   l'appareil : checkSelfPermission pour les permissions, AppOps
   pour les opérations spéciales. Un droit non vérifié n'active
   aucune fonction.
5. Fermeture de la session, déconnexion, aucun shell laissé ouvert.
6. Révocation à tout moment depuis Nuvia ou les réglages système,
   retour au mode classique, favoris et préférences conservés.

## Inventaire des permissions, justification de chacune

Statut uniforme : UNVERIFIED. Rien n'est affirmé accessible avant
mesure sur chaque classe d'appareil (MiBox cas négatif, TV HDMI,
TV DVB, TV AOSP, projecteur, Fire TV). Le détail machine est dans
PermissionInventory, avec risque, révocation et repli classique
pour chaque ligne.

- READ_LOGS, accord ADB possible à vérifier : diagnostics élargis
  NUV-LUM-003 sur demande explicite. Risque journaux tiers, export
  seulement anonymisé après aperçu. Repli : journaux propres à
  Nuvia.
- DUMP, accord ADB possible à vérifier : état de services pour
  HOME, entrées et audio. Risque sorties sensibles, bornage et
  anonymisation. Repli : capacités publiques.
- WRITE_SECURE_SETTINGS : aucun besoin produit établi, ligne
  d'étude pour écarter l'usage ; recommandation de ne pas
  l'accorder sans besoin prouvé et arbitrage architecte. Repli :
  écrans de réglages publics.
- PACKAGE_USAGE_STATS, AppOp : récents d'usage si le produit le
  retient un jour, traitement local. Repli : favoris et récents
  propres à Nuvia.
- SYSTEM_ALERT_WINDOW, AppOp : aucun besoin établi pour un
  lanceur HOME, par défaut écartée. Repli : interface HOME normale.
- REQUEST_INSTALL_PACKAGES : écran système et consentement, pas un
  accord ADB silencieux ; relève du chantier mises à jour, avec
  vérifications taille, SHA-256, package et signature, jamais
  d'installation silencieuse. Repli : installation guidée.
- BIND_ACCESSIBILITY_SERVICE : non accordable, refusé par
  conception, un service d'accessibilité n'est pas un outil de
  lanceur. Repli : API publiques et focus D-pad.
- QUERY_ALL_PACKAGES : seulement si la visibilité ciblée est
  prouvée insuffisante sur un appareil donné ; par défaut écartée.
  Repli : visibilité ciblée du catalogue couche plateforme.

Aucune de ces permissions n'est requise par le cœur : le contrat
l'interdit par construction, et un test le vérifie.

## Révocation et retour au classique

- Permission : adb shell pm revoke io.nuvia.tv <permission>, puis
  vérification réelle du droit, jamais supposée.
- AppOp : adb shell appops set io.nuvia.tv <op> ignore, puis
  vérification AppOps.
- Rôle et autorisation d'installation : réglages système, geste
  utilisateur.
- Après révocation : mode classique immédiat, fonctions concernées
  masquées ou repliées proprement, aucune donnée perdue, aucune
  réinstallation nécessaire.

## Contrats livrés

feature/provisioning, Kotlin pur, politique seulement, aucun code
d'exécution ADB : modes classique et externe facultatif, machine à
états de consentement avec appairage, périmètre explicite, durée
plafonnée à 30 jours, expiration retombant en classique, révocation
finale, inventaire justifié, garde-fous de session interdisant
shell permanent, root et reconnexion automatique par construction.
13 tests écrits, non exécutés localement, le clone local ayant
échoué un contrôle de risque d'exécution du runtime ; la CI
tranchera après câblage du module par l'architecte.

## Coordination

- couche plateforme, plateforme : vérifications réelles de droits et AppOps,
  écrans système résolus par intent, preuves par appareil.
- couche interface, interface : parcours de consentement D-pad, refus aussi
  visible que l'accord, état du mode et révocation dans les
  réglages.
- Architecte : include(":feature:provisioning") au Gradle racine,
  décision sur l'outil externe éventuel, aucun dépôt séparé avant
  son arbitrage, conformément à l'ADR.

## Limites dites

- Aucune accessibilité de droit n'est établie : tout est à mesurer
  sur appareils réels, classe par classe, avec SHA et build exacts.
- Les commandes citées sont la procédure d'étude et de révocation,
  pas un résultat : elles n'ont pas été exécutées dans cette
  tranche.

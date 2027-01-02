# NUV-SEC-001 — Qualité (lint, JaCoCo, CodeQL) et M6 protections

Ordre d'Imad du 2027-01-02, budget 0 €. NO GO maintenus : fusion vers
`main`, publication, installation MiBox, secrets, signature durable.

## PR n°41 lint/JaCoCo : état prouvé et limite d'accès

- Tête `d8aff8a`, run 53307243096 `Static analysis and coverage
  (candidate)` : terminé, succès, 15/15 étapes vertes, dont lint
  Android, couverture JaCoCo, compteurs et upload d'artefact.
- Limite exacte : les helpers GitHub disponibles n'exposent ni les
  artefacts ni les logs de run (sous-commandes limitées à branches,
  contents, runs, run, statuses, écritures fichier/PR). Les compteurs
  `LINT_TOTAL` et les pourcentages JaCoCo par module, imprimés dans le
  log et joints en artefact `static-coverage-candidate-reports`
  (rétention 14 jours), ne sont donc pas lisibles depuis cet audit :
  aucune mesure initiale chiffrée n'est inventée ici.
- Conséquence : les seuils ci-dessous sont progressifs et conditionnés
  à la première lecture des compteurs (artefact téléchargé par un
  canal qui y a accès, ou compteurs republiés dans le résumé du run).
  Amélioration proposée sans coût : écrire aussi les compteurs dans
  `$GITHUB_STEP_SUMMARY` du workflow candidat, lisible sans artefact.

## Seuils progressifs chiffrés proposés

Lint Android (`:app` + `:platform:android`, baseline à figer) :

1. Palier 0 (mesure) : baseline committée égale aux compteurs du
   premier run lu ; aucun seuil bloquant, rapport à chaque PR candidate.
2. Palier 1 : 0 nouvelle issue de sévérité `error` ou `fatal` par PR ;
   total `warning` en baisse ou égal, jamais en hausse.
3. Palier 2 : `error`/`fatal` = 0 au total ; `warning` réduit de 25 %
   par rapport à la baseline, puis 50 %, par lots relus.
4. Promotion dans la porte d'intégration seulement après 3 runs
   verts consécutifs au palier 2 sur la candidate.

JaCoCo JVM (4 modules mesurés : `core:model`, `feature:updates`,
`feature:diagnostics`, `feature:provisioning`) :

1. Palier 0 : pourcentages ligne/branche par module publiés, aucun
   seuil ; d'abord ajouter les artefacts JaCoCo aux métadonnées de
   vérification régénérées pour quitter le mode `lenient` de l'étape
   de mesure et revenir en `strict` partout.
2. Palier 1 : plancher par module = mesure initiale arrondie à
   l'inférieur au multiple de 5 % ; aucune régression de plus de
   1 point par PR.
3. Palier 2 : +5 points de couverture ligne par module et par jalon,
   cible 70 % ligne / 60 % branche sur `core:model`, 60 % / 50 % sur
   les 3 modules `feature`, sans baisser un plancher déjà atteint.
4. Extension aux modules Android seulement après le palier 1 JVM.

## CodeQL TV (cette branche)

- État avant : `nuvia-design` a CodeQL en configuration par défaut
  GitHub (workflow dynamique `dynamic/github-code-scanning/codeql`,
  aucun fichier ni SHA d'action dans le dépôt) ; `nuvia-tv` n'a aucun
  workflow CodeQL. Les SHA `checkout`, `setup-java`, `setup-android`
  et `upload-artifact` sont repris des workflows TV existants ; le SHA
  `github/codeql-action` v4.39.7 (`536ab0cf…`, correctif de sécurité
  GHSA-r4rr-x8p7-qv2x) vient de l'amont, faute de pin dans Design.
- Workflow `.github/workflows/codeql.yml`, requêtes
  `security-extended`, permissions `contents: read` seulement, deux
  jobs : `actions` bloquant (analyse des workflows) et `java-kotlin`
  non bloquant tant que l'extracteur échoue (voir blocage ci-dessous).
- Blocage java-kotlin prouvé, non dissimulé : 9 runs rouges
  (53308978859, 53309497905, 53310160596, 53310856607, 53311574528,
  53311899156, 53312391309, 53312851997, 53313100251). Build tracé
  manuel `assembleDebug` strict, compilation Kotlin seule en
  processus sans cache, modules JVM seuls : le build échoue sous
  l'extracteur alors que le même build sans CodeQL passe ; autobuild
  finalise une base vide, extraction Kotlin intégrée AGP 9
  défaillante. Le job reste visible avec ses étapes en échec et
  deviendra bloquant dès qu'un run produira un SARIF avec des
  sources Kotlin extraites.
- Résultats en artefact SARIF comptés dans le log (`CODEQL_TOTAL`),
  `upload: never` : l'upload vers code scanning exige son activation
  sur le dépôt et `security-events: write`, geste séparé ci-dessous.
  Aucun seuil bloquant au premier run : baseline d'abord, puis
  0 nouveau résultat `error`, comme le lint.

## M6 — protections de `main` : vérifié et geste restant

Vérifié par API le 2027-01-02 : `main` est marquée `protected: true`
sur `Scripted27/nuvia-tv` (`db3915a`) et `Scripted27/nuvia-design`
(`aef6fd3`) ; aucun statut combiné sur les têtes `main` (0 statut).
Les helpers ne lisent pas le détail des règles de protection : le
contenu exact des règles actuelles n'est pas prouvé ici. Le job porte
existe : `NUVIA Integration Gate` dans `integration-gate.yml`,
déclenché sur PR et push vers `main`, exigeant les 5 jobs obligatoires.

Geste exact restant pour Imad, par dépôt (TV puis Design) :
GitHub → dépôt → Settings → Branches → règle de protection de `main`
(ou Rules → Rulesets) → cocher « Require status checks to pass before
merging » → ajouter le check `NUVIA Integration Gate` → cocher
« Require branches to be up to date before merging » → Save changes.
Vérification ensuite : une PR vers `main` doit afficher le check
`NUVIA Integration Gate` comme requis avant fusion. Aucune fusion
n'est faite par ce lot.


### Qualification de la branche finale

La CI 53321130623 (`96c357f`) a réussi CodeQL Actions, Core model, régressions et SHA indépendant. CodeQL Java/Kotlin a refusé explicitement Kotlin 2.5.0 (extracteur 2.27.7, versions acceptées < 2.4.30). Ne pas rétrograder le compilateur de production ni masquer ce statut. Le gate exige désormais tous les jobs. L'analyse Java/Kotlin complète reste bloquée jusqu'à une version d'extracteur compatible, ou une politique d'analyse alternative explicitement qualifiée sans confusion avec CodeQL.

Le rapport `build-environment-proof` artefact 18475302221 a été téléchargé. Le parseur de versions effectivement sélectionnées a interrogé OSV en lot sur 116 coordonnées distinctes du classpath racine TV : 0 avis à cette date, y compris httpmime 4.5.14 et checker-qual 3.43.0. Ce n'est pas le graphe inclus Design ni le runtime APK ; le gate ajoute les graphes release/debug réels.

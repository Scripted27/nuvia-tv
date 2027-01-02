# NUV-LUM-001 — tranche 1 : contrats et tests de mise à jour

Date : 2027-01-01. Base : `socle initial` à `223cc65`
(main `12ae8c6`, PR n°1 tête `223cc65`). Branche locale préparée :
`feature/updates-contracts`. Aucun push, aucune fusion, aucune dépense.

## Analyse CI existante

Workflow unique `Core model` (`.github/workflows/core-model.yml`) :
déclencheurs `pull_request` et `push` sur `socle initial`,
permissions `contents: read`, JDK 17 Temurin, Gradle 9.9.4,
`gradle --no-daemon :core:model:test --stacktrace`.
Runs vérifiés par contrats qualité : push `53158708126` et pull_request
`53158714463`, tous deux en succès. Limites : un seul module testé,
aucun cache de dépendances explicite, aucune compilation APK,
aucun test d'interface D-pad, aucune vérification de signature.

## Fichiers préparés (périmètre réservé uniquement)

- `feature/updates/src/main/kotlin/io/nuvia/tv/updates/UpdateContracts.kt` :
  contrats purs Kotlin sans dépendance Android. Source officielle unique
  `Scripted27/nuvia-tv` releases, hôtes de téléchargement approuvés,
  canaux Stable (défaut) et Alpha (prerelease explicite), modèle de
  release (tag, versionCode, notes, asset APK, taille, SHA-256),
  comparaison versionCode strictement supérieure (égal = à jour,
  inférieur = rétrogradation refusée), validation package
  `io.nuvia.tv`, taille, format SHA-256, extension APK, URL approuvée,
  vérification du fichier téléchargé (taille, empreinte, package,
  versionCode, compatibilité de signature), machine à états
  (vérification, disponible, téléchargement, vérification, prêt à
  installer, erreurs, annulation), politique de vérification
  automatique configurable, hors ligne jamais bloquant (retour à Idle),
  reprise après interruption bornée à la taille attendue.
- `feature/updates/src/test/kotlin/io/nuvia/tv/updates/UpdateContractsTest.kt` :
  15 tests unitaires de sécurité : version nouvelle/identique/ancienne,
  prerelease selon canal, sélection de la dernière release, package
  incompatible, taille invalide, checksum mal formé puis incohérent,
  URL non approuvée et HTTP refusé, non-APK refusé, signature
  incompatible, rétrogradation du fichier téléchargé, hors ligne non
  bloquant, erreur réseau reprenable, annulation, parcours complet
  jusqu'à prêt à installer, échec de vérification non reprenable,
  politique automatique, reprise après interruption.
- `feature/updates/build.gradle.kts` : même forme que `core:model`
  (Kotlin JVM, toolchain 17, kotlin-test, JUnit Platform).
- `.github/workflows/feature-updates.yml` : brouillon, permissions
  `contents: read`, JDK 17, Gradle 9.9.4, `:feature:updates:test`,
  déclenché seulement sur les chemins du périmètre.

## Proposition à coordonner avec l'architecte (non appliquée)

`settings.gradle.kts` (Gradle racine, hors périmètre) n'inclut que
`:core:model`. Ajouter `include(":feature:updates")` est nécessaire
pour que le workflow brouillon et les tests s'exécutent. Aucune
modification du Gradle racine ni des contrats communs dans cette tranche.

## Commandes exécutées et résultats exacts

- Clone local du dépôt et création de la branche locale
  `feature/updates-contracts` depuis `223cc65` : réussis.
- Lecture de `AGENTS.md`, `docs/adr/updates.md`,
  `.github/workflows/core-model.yml`, `settings.gradle.kts`,
  `core/model/build.gradle.kts` : faite.
- Tests Gradle locaux : NON exécutés. Le contenu cloné a échoué un
  contrôle de risque d'exécution côté runtime ; aucun code du dépôt
  n'a été compilé ni testé localement, et le module n'est de toute
  façon pas encore inclus dans `settings.gradle.kts`. La CI tranchera
  après l'ajout coordonné de l'include. Aucun résultat de test inventé.

## Limitations

- Contrats et logique pure uniquement : aucun téléchargement réel,
  aucun PackageInstaller, aucune interface D-pad dans cette tranche
  (coordination couche plateforme pour la couche Android, couche interface pour l'interface).
- Compatibilité de signature représentée par un booléen fourni par la
  couche Android ; la comparaison réelle des certificats reste à faire.
- Aucune clé de signature créée ni choisie : décision du propriétaire.
- Aucune publication, aucune release, aucun secret.

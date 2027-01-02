# Protocole deux APK techniques A vers B — conservation des données

Objet : tester la conservation des données lors d'une
mise à jour, avec deux APK techniques compatibles produits par la
CI intégrée. Aucune clé de production dans Git, aucune publication
officielle, aucune dépense.

## Identité commune obligatoire

- Même package : io.nuvia.tv.
- Même signature technique pour A et B, clé technique de CI ou de
  test détenue hors Git, jamais la clé de production du
  propriétaire, jamais une clé créée à sa place.
- versionCode strictement croissant : B supérieur à A, par exemple
  A en versionCode N et B en N+1, versionName distincte et lisible.
- Même minSdk et cible compatibles avec l'appareil de test.
- Empreintes SHA-256 et tailles des deux APK consignées avant
  installation, avec SHA Git exact de chaque build et lien du run
  CI qui les a produits.

## Préparation de l'appareil

1. Relever l'état avant : modèle, build Android, rôle HOME actuel,
   présence ou absence de io.nuvia.tv, espace libre.
2. Installer A en installation neuve, jamais par-dessus une autre
   signature ; si une signature incompatible est présente, s'arrêter
   et rapporter, ne jamais désinstaller pour contourner.
3. Lancer A, accomplir le parcours de premier lancement, choisir
   le type d'appareil si l'écran existe.

## Données à semer dans A

- Favoris : au moins trois applications, dans un ordre connu.
- Préférences : thème et réglages visibles, canal de mise à jour,
  choix de type d'appareil, ordre ou tri du catalogue si présent.
- Rôle HOME : définir Nuvia comme lanceur par le choix système si
  l'appareil le permet, relever le résultat exact, y compris un
  refus OEM, sans forcer par ADB sur un appareil utilisateur.
- État de navigation : dernier onglet et position de focus si
  l'interface les conserve.

## Mise à jour A vers B

1. Vérifier B avant proposition : taille, SHA-256, package
   io.nuvia.tv, versionCode supérieur, signature compatible avec A
   installé, selon les contrats feature/updates.
2. Installer B par-dessus A par le parcours normal avec
   consentement système, sans désinstallation, sans effacement des
   données.
3. Relever le résultat d'installation exact, succès ou refus
   système, avec le message affiché.

## Vérifications après B

- Version installée : versionCode et versionName de B, via les
  informations d'application installée de couche plateforme.
- Favoris : mêmes applications, même ordre, aucune perte ni
  doublon.
- Préférences : thème, canal, type d'appareil et réglages
  inchangés, sauf migration documentée et annoncée.
- Rôle HOME : inchangé, touche HOME physique testée, retour au
  lanceur après lancement d'une application.
- Catalogue : applications toujours découvertes et lançables, hors
  ligne compris.
- Diagnostics : aucun crash au premier lancement de B, événements
  structurés présents si le lot diagnostics est intégré.

## Cas négatifs à rapporter, pas à contourner

- Signature B différente : refus attendu, rapporter le message,
  ne pas désinstaller A pour forcer.
- versionCode B égal ou inférieur : refus attendu par la politique
  de mise à jour.
- Rôle HOME refusé par l'OEM : relever le comportement exact,
  lanceur d'origine préservé.

## Fiche de preuves

Pour chaque exécution : appareil et build, SHA Git de A et B, runs
CI, tailles en mégaoctets, SHA-256 des deux APK, versionCodes,
état HOME avant et après, liste des favoris avant et après,
préférences relevées, résultat d'installation, écarts constatés.
Aucune mesure inventée : un point non exécuté est écrit non
exécuté.

## Coordination

- couche plateforme : informations d'application installée, catalogue,
  persistance DataStore, protocole MiBox.
- couche interface : favoris, préférences visibles, focus et retour HOME.
- Architecte : production des deux APK techniques en CI intégrée,
  conservation des artefacts, câblage des modules.

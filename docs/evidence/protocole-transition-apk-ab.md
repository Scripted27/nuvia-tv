# Archive historique — non autorisante

> Rapport recopié de PR5, état historique non revérifié. NO GO MiBox, signature et distribution. Le protocole courant est [protocole-apk-a-vers-b-conservation.md](protocole-apk-a-vers-b-conservation.md). Aucun scénario d'installation ne peut être exécuté sans autorisation explicite.

# Protocole de transition APK A/B — NUV-LUM-005/006, priorité transversale

## État connu
- APK A installé sur la MiBox : io.nuvia.tv, 0.1.0-alpha.1, versionCode 1,
  certificat debug 32ac0a174ea473499fd22da06181772628a267dbf875cfbc7a5acf75eca2f5ab,
  source 35d6920, HOME launcherx inchangé. Ne pas désinstaller.
- La disponibilité de la clé debug de A n'est pas établie côté Lumo :
  aucun keystore de test n'est présent dans le dépôt ni sur la machine de Lumo,
  et aucune clé privée ne doit entrer dans Git.

## Branche 1 — clé debug de A disponible
1. L'architecte ou Noisette confirme où vit la clé, sans la publier.
2. APK B : même package, versionCode supérieur, même signature.
3. Fournir SHA-256, taille en mégaoctets, version, empreinte certificat,
   commit source, CI tête exacte avant tout essai.
4. Noisette installe B par-dessus A, sans désinstallation, compare favoris,
   ordre et préférences valeur par valeur.

## Branche 2 — clé debug de A indisponible
1. Nouveau couple A2/B2 signé avec une même clé de test contrôlée,
   distincte de la production, jamais dans Git.
2. Transition soumise à Imad avant toute intervention sur la MiBox :
   l'APK actuel reste en place tant que le protocole n'est pas validé,
   car une signature différente interdit la mise à jour par-dessus.
3. A2 installé seulement après validation du protocole, données semées,
   puis B2 par-dessus, mêmes vérifications que la branche 1.
4. Scénarios négatifs rapportés sans contournement : signature différente,
   rétrogradation, interruption.

## Gouvernance
Signature de production : décision exclusive d'Imad. Aucune fusion,
publication, dépense ni limite arbitraire.

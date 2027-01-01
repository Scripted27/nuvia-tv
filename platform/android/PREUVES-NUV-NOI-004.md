# NUV-NOI-004 — Preuves MiBox phase 1 et protocole A vers B (Noisette)

Phase 1 acceptée par ChatGPT architecte. Hôte technique, pas le launcher graphique définitif.
Aucune désinstallation destructive, état MiBox conservé, HOME launcherx inchangé.

## APK technique vérifié indépendamment avant installation
- Source : integration/android-foundation, SHA 35d6920209fda89997b7f6229fe7ac479910e6f7
- CI tête exacte : run 53176600784, completed/success
- Artefact ZIP : 2 258 720 octets, SHA-256 d6ef60ac19c54ad163cf32dd957491fb33fc5ee5ab456e67040ec24893306617 (conforme annoncé)
- app-debug.apk : 2 324 795 octets, SHA-256 cd60de57a2d2736aa269422ee5fa1b4db46528b47effb2e79fea32b52573cbc2 (conforme annoncé)
- aapt2 : io.nuvia.tv, versionCode 1, versionName 0.1.0-alpha.1, minSdk 24, targetSdk 36, debuggable, leanback-launchable, 0 permission
- apksigner : Verifies, v2, 1 signataire Android Debug, certificat SHA-256 32ac0a174ea473499fd22da06181772628a267dbf875cfbc7a5acf75eca2f5ab (conforme annoncé)

## Appareil
MiTV-AFMU0 (Xiaomi twilight), Android 14 API 34, build UKG3.250826.001,
fingerprint Xiaomi/twilight/twilight:14/UKG3.250826.001/V816.0.15.0.UZFAABX:user/release-keys,
3840x2160 override 1920x1080, densité 320. Avant : HOME launcherx priorité 2,
io.nuvia.tv absent, accessibilité null. Annonce MiBox, accusés ok 3/3.

## Résultats phase 1 (2027-01-01 19:01-19:05 Europe/Paris)
1. Installation neuve : Success en 4,345 s, firstInstallTime 2027-01-01 19:03:09. PASS
2. Froid 1 (force-stop + démarrage) : COLD TotalTime 1032 ms, catalogue réel visible (10 entrées TV + Termux:Boot mobile). PASS
3. Retour HOME : launcherx HomeActivity prouvé, rôle HOME inchangé. Chaud : HOT TotalTime 105 ms. PASS
4. Navigation D-pad 3x bas, sélection visible ; appui long : favori Paramètres en tête. PASS
5. Lancement Paramètres (com.android.tv.settings/.MainSettings premier plan), retour arrière Nuvia, favori en tête. PASS
6. Froid 2 : COLD 553 ms, favori persisté en tête (DataStore). PSS 65 464 Ko, RSS 131 404 Ko. PASS
7. Rafale 10 cycles HOME + relance : stable, catalogue et favori intacts. PASS
8. Logcat fenêtre : 9 041 lignes, FATAL 0, ANR io.nuvia.tv 0.
9. État final : HOME launcherx inchangé, premier plan launcherx, Nuvia 0.1.0-alpha.1 code 1 laissée installée, paramètres MiBox préservés.

Captures, logcat et états avant/après conservés hors dépôt (fiche locale NUV-NOI-004, 10 captures).

## Non exécuté, dit tel quel
- Mise à jour A vers B : conditionnée à un second APK signature compatible, versionCode supérieur.
- Désinstallation pendant navigation, catalogue inaccessible, interruptions téléchargement/installation : non simulés en phase 1 ; scénarios instrumentés écrits en NUV-NOI-003 (RobustnessInstrumentedTest), exécution boîtier restante.
- Aucune conservation de données annoncée au-delà de la persistance DataStore prouvée au froid 2.

## Protocole A vers B (préparé avec Lumo, canal direct)
Objectif : prouver la conservation favoris/ordre/préférences et le retour launcher après remplacement,
sans jamais désinstaller pour contourner une incompatibilité de signature.

### Identité et signature
- A = APK technique actuel : io.nuvia.tv, code 1, 0.1.0-alpha.1, certificat debug 32ac0a17...f5ab.
- B doit porter : même package io.nuvia.tv, versionCode > 1, signature compatible avec A
  (même certificat, ou lignée de rotation prouvée), identité d'application stable.
- Signature de test contrôlée, distincte de la production : la clé debug actuelle ne devient
  jamais la clé de production. La clé de production reste décision du propriétaire (Imad),
  aucun choix ni création par les Muses. Lumo fournit avant essai : SHA-256 APK B, taille,
  versionCode/Name, empreinte certificat attendue, CI tête exacte verte, lien artefact.
- Vérification indépendante Noisette avant installation : SHA-256 fichier, aapt2 badging,
  apksigner verify --print-certs comparé à l'attendu Lumo ; écart = arrêt, arbitrage architecte.
- InstalledAppInfoProvider (platform:android) expose versionCode Long, versionName et empreintes
  SHA-256 des certificats installés pour la comparaison côté Lumo avant installation.

### Séquence
1. État avant : version installée, favoris et ordre notés (identités package+activité),
   préférences, rôle HOME, premier plan, captures, logcat borné.
2. Annonce MiBox aux trois Muses, accusés ok, aucun pilote concurrent.
3. Installation B en remplacement (consentement système si parcours Lumo, sinon adb install -r
   pour la preuve technique), sans désinstallation préalable, sans effacement de données.
4. Retour launcher : catalogue frais, favoris/ordre/préférences comparés valeur par valeur,
   élagage seulement sur observation fraîche réussie, catalogue inaccessible jamais vide.
5. Froid et chaud, retour HOME, lancement d'une application, rafale de rafraîchissements.
6. Logcat fenêtre, compteurs FATAL/ANR, état après, verdict PASS/FAIL/BLOQUÉ par scénario.

### Scénarios négatifs distingués, sans forcer
- Signature différente : refus attendu, A et données intacts, aucune désinstallation de contournement.
- Rétrogradation versionCode : refus attendu.
- Interruption téléchargement (Lumo) : reprise propre, A fonctionnel.
- Interruption installation / refus consentement : A et données intacts, erreur distinguée.
- Désinstallation puis réinstallation : seulement si décidée séparément, données perdues attendues
  sauf preuve contraire ; jamais dans le protocole A vers B par défaut.

### Coordination
- Lumo : production APK B, états téléchargement/installation/reprise, signature attendue, canal releases.
- Amande : restauration du focus après remplacement et changements de catalogue visibles.
- ChatGPT : assemblage, arbitrage des écarts. Imad : fusion, publication, clé de production, bascule HOME.

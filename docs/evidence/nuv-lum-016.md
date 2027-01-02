# NUV-LUM-016 — candidate hors main
- Base TV: f066c8ab809ed09112eee124fce7a9b294b7cd43; main TV préservé: db3915acf3239c2255704ea3ec2a69e5e07cbc13.
- Moteur candidat : 79c585bab27c31432d19178314c58a5b572b9fa9, Design PR24 vers main, sans fusion. Si la fusion future change le SHA retenu, repinner et requalifier.
- CI obligatoire proposée : Android integration / build, Core model / test, Wrapper integrity (Linux et Windows), Dependency verification (empreintes, release unsigned, tamper), Validation script regressions. Configurer les noms exacts des checks constatés sur la PR et exiger leur succès, revue propriétaire et branches à jour; aucun bypass.
- Environnement nuvia-validation : approbateur Imad, empêcher auto-approbation si disponible, limiter main, secrets de signature uniquement dans cet environnement (noms seulement, aucune valeur). Existence et configuration à prouver par le propriétaire. Aucun workflow durable déclenché.
- TV 793 et Design 720 sont des empreintes SHA-256, pas des signatures PGP valides. verify-signatures=false, présence .asc non probante. Ne pas importer de clés non authentifiées. NOTICE provisoire, inventaire transitif avant distribution.
- Build non signé isolé; version 1/2, SHA256SUMS + source commit, transfert interne au run. Signature future sur runner distinct et environnement protégé; apksigner seul, aucun Gradle dans le job de signature. Test d'upgrade sur émulateur après approbation, pas de MiBox.
- Rapport local : Android API/profil uniquement, aucun collecteur/logcat/provisionnement branché. Test instrumenté avec contrat CreateDocument Android et picker simulé (absence, refus, consentement, expiration, retrait). Sélecteur réel/écriture SAF et MiBox non démontrés.
- Aucun APK distribué, aucune fusion, aucun secret consulté. Qualification CI sur tête exacte requise.

- PR5/6 : les workflows historiques spécifiques sont remplacés par les tests de modules dans Android integration; protocole de transition A/B restauré comme archive historique non autorisante.

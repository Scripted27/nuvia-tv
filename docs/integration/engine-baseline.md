# Référence du moteur

Dépôt : [Scripted27/nuvia-design](https://github.com/Scripted27/nuvia-design). Révision de travail épinglée : `8b3859389a6080cbd9b0756c1849781b00ae44a4` (Design #27, qualification en cours). Révision historique NUV-LUM-016 : `79c585bab27c31432d19178314c58a5b572b9fa9`.

- Correctif moteur inclus : `750e6c5b575a2186cee0d0b91e83725b1a9038f8`, CI moteur [53229899290](https://github.com/Scripted27/nuvia-design/actions/runs/53229899290).
- CI hôte qualifiée sur la tête PR #29 `9f5da1a5c5c2e6e68ec65711d34be4264f80af65` : Android [53234319050](https://github.com/Scripted27/nuvia-tv/actions/runs/53234319050) et Core [53234318951](https://github.com/Scripted27/nuvia-tv/actions/runs/53234318951), succès. Toute tête ultérieure exige sa propre CI tête exacte.
- JDK 17, Gradle 9.9.4, SDK 37.1 ; vérifier la configuration exacte dans le workflow.

CI Design historique de PR24 : [53289753566](https://github.com/Scripted27/nuvia-design/actions/runs/53289753566). CI TV historique sur `f804fa5ac69c683a74f6c0015daeafdde3446d0e` : [53292878749](https://github.com/Scripted27/nuvia-tv/actions/runs/53292878749). Vérifier localement `git -C ../nuvia-design rev-parse HEAD` et l’absence de modifications des sources avant compilation.

Le build composite substitue les modules du moteur via la frontière design:bridge. Ne jamais substituer une branche mouvante ni copier les sources moteur. Une qualification physique et la distribution restent distinctes de la CI.

# Référence du moteur

Dépôt : [Scripted27/nuvia-design](https://github.com/Scripted27/nuvia-design). Révision épinglée : `750e6c5b575a2186cee0d0b91e83725b1a9038f8`.

- CI moteur : [53205987287](https://github.com/Scripted27/nuvia-design/actions/runs/53205987287).
- CI hôte à l'étape moteur : [53210286572](https://github.com/Scripted27/nuvia-tv/actions/runs/53210286572) sur 390ba64.
- JDK 17, Gradle 9.9.4, SDK 37.1 ; vérifier la configuration exacte dans le workflow.

Le build composite substitue les modules du moteur via la frontière design:bridge. Ne jamais substituer une branche mouvante ni copier les sources moteur. Une qualification physique et la distribution restent distinctes de la CI.

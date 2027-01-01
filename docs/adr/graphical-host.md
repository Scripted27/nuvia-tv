# Hôte graphique d’intégration

Le contrat DeviceCapabilities de 5f6f1c06 est commun à la pile plateforme 996e82b0 et aux écrans 6f157045. La variante PR 9 reste hors intégration. Le moteur c77d0e1c est requis dans le répertoire voisin nuvia-design pour tout build Android. Le bridge demeure le seul accès Gradle au moteur.

Commande depuis nuvia-tv avec la chaîne de compilation du workflow Android integration

    gradle -PandroidBuild=true :app:testDebugUnitTest :platform:android:testDebugUnitTest :feature:home:testDebugUnitTest :feature:apps:testDebugUnitTest :feature:settings:testDebugUnitTest :feature:live:testDebugUnitTest :app:assembleDebug

L’activité conserve le catalogue et les favoris DataStore. Les préférences graphiques restent en mémoire pendant la session. L’entrée Live dépend des sources exploitables. L’ouverture et la fermeture de TvView appartiennent à l’hôte. Vérifier la navigation et les interruptions sur matériel avant toute qualification.

L’artefact graphique debug reste code 1. Il ne constitue pas le paquet de migration B. Aucune clé de production, distribution, modification du HOME système ou installation sur appareil n’est incluse.

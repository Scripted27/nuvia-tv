# Nuvia TV

Launcher Android TV adaptatif, construit en Kotlin et Jetpack Compose sur le moteur indépendant [Nuvia Design](https://github.com/Scripted27/nuvia-design).

**Statut : alpha de développement — aucune distribution officielle.** Package : `io.nuvia.tv`.

## Produit

Catalogue et lancement d'applications, favoris persistants, navigation D-pad, réglages et adaptation aux capacités réellement observées. Les sources physiques et la vidéo dépendent des API et du matériel disponibles. Les diagnostics, le provisionnement et les mises à jour restent soumis à consentement et qualification.

## Architecture

| Module | Responsabilité |
| --- | --- |
| `app` | Composition, activité HOME, cycle de vie |
| `core:model` | Contrats métier indépendants d'Android |
| `platform:android` | Catalogue, persistance, capacités et services système |
| `design:bridge` | Frontière unique vers Nuvia Design |
| `feature:home`, `apps`, `settings`, `live` | Expérience TV |
| `feature:updates`, `diagnostics`, `provisioning` | Politiques et contrats spécialisés |

## Développement

JDK 17, Gradle 9.9.4, SDK Android 36 et 37.1 pour le build Android. minSdk 24, targetSdk 36. Utiliser un environnement conforme au workflow, sans supposer la disponibilité d'un wrapper.

```sh
gradle --no-daemon :core:model:test :feature:updates:test :feature:diagnostics:test :feature:provisioning:test
```

Pour Android, placer Nuvia Design dans le dossier frère `../nuvia-design`, au SHA exact indiqué dans le [workflow Android](.github/workflows/android-integration.yml).

```sh
gradle --no-daemon -PandroidBuild=true :app:assembleDebug
```

## Qualification et contribution

- [Plan maître](docs/MASTER.md) et [état d'assemblage](docs/integration/assembly.md).
- [Référence moteur](docs/integration/engine-baseline.md).
- [Règles de contribution](AGENTS.md).
- [Intégration INT-V34](https://github.com/Scripted27/nuvia-tv/pull/19).

Les preuves CI doivent correspondre au SHA exact. Un APK debug de CI n'est pas une distribution ni une preuve physique. Aucun accès privilégié, contournement OEM, secret dans Git ou publication sans validation du propriétaire. Ne pas modifier main directement. Les droits et notices de distribution restent à vérifier.

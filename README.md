![Nuvia TV — accueil Android TV](docs/assets/nuvia-tv.svg)

# Nuvia TV

**Retrouver ses applications, lancer un favori et revenir à l’accueil avec la télécommande.** Nuvia TV est un lanceur Android TV qui adapte ses écrans aux fonctions réellement disponibles sur l’appareil.

[Découvrir le projet](#au-quotidien) · [Compiler](#compilation) · [Architecture](docs/MASTER.md) · [Intégration](docs/integration/assembly.md)

> **Alpha de développement** · Android 7.0 et plus (API 24) · `io.nuvia.tv`  
> La qualification sur appareil physique reste à effectuer. Aucun APK officiel n’est distribué.

## Au quotidien

| Écran | Utilisation |
| --- | --- |
| [Accueil](feature/home/) | Retrouver les favoris et ouvrir directement le premier depuis la bannière. |
| [Applications](feature/apps/) | Parcourir le catalogue local, lancer une application avec **OK** et modifier ses favoris avec **Menu**. |
| [Réglages](feature/settings/) | Choisir un profil de rendu et accéder aux réglages système que l’appareil sait ouvrir. |
| [Sources TV](feature/live/) | Accéder aux entrées utilisables quand la plateforme en détecte. La rubrique disparaît en leur absence. |

L’accueil fonctionne sans compte ni connexion réseau. Les préférences sont stockées localement. Le choix du lanceur par défaut reste sous le contrôle d’Android et de l’utilisateur.

## Architecture

L’[application](app/) assemble les écrans et gère le cycle de vie. Le [modèle Kotlin](core/model/) définit les contrats du catalogue, des applications et des capacités. La [plateforme Android](platform/android/) assure la découverte des applications, le lancement, la persistance et les interactions système.

Le [module de liaison](design/bridge/) donne accès à [Nuvia Design](https://github.com/Scripted27/nuvia-design), le moteur Compose partagé. Le workflow vérifie sa révision avant compilation.

## Compilation

Préparer JDK 17 et Gradle 9.9.4. Pour la compilation Android, installer les plateformes SDK 36 et 37.1. Exécuter les commandes depuis la racine de Nuvia TV.

**1. Vérifier les contrats Kotlin seuls**

```sh
gradle --no-daemon :core:model:test :feature:updates:test \
  :feature:diagnostics:test :feature:provisioning:test
```

**2. Préparer le moteur dans un nouveau dossier voisin**

```sh
git clone https://github.com/Scripted27/nuvia-design.git ../nuvia-design
git -C ../nuvia-design checkout --detach 3b3a5d87fec397689c902cd1f315e4ba438fda53
```

**3. Assembler et tester l’interface**

```sh
gradle --no-daemon -PandroidBuild=true :app:assembleDebug \
  :feature:home:testDebugUnitTest :feature:settings:testDebugUnitTest
```

Le fichier de développement se trouve dans `app/build/outputs/apk/debug/`. Le [workflow Android TV](.github/workflows/android-integration.yml) détaille les tests instrumentés et le parcours sur émulateur.

## État de validation

La [PR d’intégration](https://github.com/Scripted27/nuvia-tv/pull/19) rassemble les changements en cours. Les [diagnostics](feature/diagnostics/), le [provisionnement](feature/provisioning/) et les [mises à jour](feature/updates/) disposent de contrats testables. Leur validation de bout en bout reste ouverte, de même que la signature durable et la conservation des données après mise à jour.

[Contribuer](AGENTS.md) · [Référence du moteur](docs/integration/engine-baseline.md) · [Compatibilité matérielle](platform/android/COMPATIBILITY-MATRIX.md)

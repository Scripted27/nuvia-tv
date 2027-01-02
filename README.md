![Nuvia TV — Votre accueil Android TV](docs/showcase/cover.svg)

<p align="center"><strong>Vos applications préférées à portée de télécommande.</strong></p>

<p align="center"><a href="#telecommande">Télécommande</a> · <a href="#apparence">Apparence</a> · <a href="#validation">Tests</a> · <a href="#developpement">Code source</a></p>

Nuvia TV est un écran d’accueil pour Android TV. Choisissez vos favoris à la télécommande et retrouvez le premier en grand, prêt à ouvrir. Le catalogue et les favoris fonctionnent hors ligne, sans compte.

![Accueil Nuvia TV avec Live TV en premier favori et le bouton Ouvrir](docs/showcase/favorite.jpg)

*Accueil après l’ajout de Live TV aux favoris. Les trois captures de cette page proviennent de la [version alpha sur émulateur Android TV 36](https://github.com/Scripted27/nuvia-tv/actions/runs/53217850973).*

<a id="telecommande"></a>
## De la liste des applications à l’accueil

Ouvrez **Applications** et déplacez le cadre bleu sur une tuile. Appuyez sur **Menu** pour l’ajouter aux favoris, puis sur **Retour** pour la retrouver à l’accueil. Le choix reste enregistré à la relance de Nuvia TV.

![Catalogue des applications installées, avec le focus sur Live TV](docs/showcase/apps.jpg)

![Dans Applications, les flèches déplacent le focus, OK ouvre une application, Menu modifie les favoris et Retour ramène à l’accueil](docs/showcase/remote.svg)

Quand vous retirez le favori sélectionné, le focus passe au voisin. Si c’était le dernier, il remonte sur **Applications**. Si vous êtes déjà dans l’en-tête, la sélection reste là où vous l’avez placée.

<a id="apparence"></a>
## Une interface adaptée à votre téléviseur

Dans **Réglages → Apparence**, choisissez le niveau d’effets visuels. Le profil **Réduit** privilégie les surfaces simples. **Équilibré** adapte les effets disponibles à l’appareil. **Enrichi** active davantage d’effets lorsque le matériel le permet. **Personnalisé** vous laisse ajuster le rendu.

![Réglages d’apparence de Nuvia TV, avec le profil Équilibré actif](docs/showcase/settings.jpg)

### Sur une box ou un téléviseur

- **Applications et favoris** restent disponibles sans connexion. Les applications lancées peuvent avoir leurs propres besoins réseau.
- **Sources TV** apparaît lorsque le système fournit une source exploitable. L’application Live TV visible dans les captures est une application installée, pas une preuve de réception vidéo.
- **Accueil par défaut** dépend des réglages Android et du constructeur. Nuvia TV ne force pas le remplacement du lanceur système.

<a id="validation"></a>
## Où en est le projet ?

**Candidate technique 0.1.0-rc.1-tech (versionCode 3), qualification en cours sur branche indépendante.** Aucun APK officiel n’est proposé au téléchargement. La validation sur appareil physique et la conservation des données après mise à jour restent à confirmer.

| Vérification sur [`56c9583`](https://github.com/Scripted27/nuvia-tv/commit/56c958354c088c67789d5d6ffadd7f15a04c91dd) | Résultat |
| --- | ---: |
| Tests JVM sur dix modules | **435 / 435** |
| Tests instrumentés sur Android TV 36 | **31 / 31** |

[Consulter le rapport de compilation et les tests](https://github.com/Scripted27/nuvia-tv/actions/runs/53217850973)

<a id="developpement"></a>
## Développement

Nuvia TV utilise **Kotlin** et **Jetpack Compose**. Le moteur [Nuvia Design](https://github.com/Scripted27/nuvia-design/pull/13) fournit les composants visuels. L’application prend en charge les favoris, le catalogue et les services Android.

| Pour explorer | Accès |
| --- | --- |
| Compiler la version alpha | [Code et instructions](https://github.com/Scripted27/nuvia-tv/tree/integration/architect-v34#compilation) |
| Comprendre les modules | [Architecture](https://github.com/Scripted27/nuvia-tv/blob/56c958354c088c67789d5d6ffadd7f15a04c91dd/docs/MASTER.md) |
| Suivre le développement | [Intégration Android TV](https://github.com/Scripted27/nuvia-tv/pull/19) |

Android 7.0 minimum (API 24) · `io.nuvia.tv` · [Scripted27](https://github.com/Scripted27)

## Propriété intellectuelle et sécurité

Copyright © 2026–2027 Belkacem BENSMAÏNE. Tous droits réservés. Dépôt public consultable, non open source. Voir la [licence propriétaire](LICENSE), les [notices tierces](NOTICE), les [conditions de contribution](CONTRIBUTING.md) et la [politique de sécurité](SECURITY.md). Les droits des tiers, les conditions GitHub et les exceptions légales applicables restent préservés.

## Compilation

Préparer JDK 17 et Gradle 9.9.4. Pour la compilation Android, installer les plateformes SDK 36 et 37.1. Exécuter les commandes depuis la racine de Nuvia TV.

**1. Vérifier les contrats Kotlin seuls**

```sh
./gradlew --no-daemon --dependency-verification strict :core:model:test :feature:updates:test \
  :feature:diagnostics:test :feature:provisioning:test
```

**2. Préparer le moteur dans un nouveau dossier voisin**

```sh
git clone https://github.com/Scripted27/nuvia-design.git ../nuvia-design
git -C ../nuvia-design checkout --detach 8b3859389a6080cbd9b0756c1849781b00ae44a4
```

**3. Assembler et tester l’interface**

```sh
./gradlew --no-daemon --dependency-verification strict -PandroidBuild=true :app:assembleDebug \
  :feature:home:testDebugUnitTest :feature:settings:testDebugUnitTest
```

Le fichier de développement se trouve dans `app/build/outputs/apk/debug/`. Le [workflow Android TV](.github/workflows/android-integration.yml) détaille les tests instrumentés et le parcours sur émulateur.


Qualification historique : [NUV-LUM-016](docs/evidence/nuv-lum-016.md). Les mesures ci-dessus ne qualifient pas le SHA courant. Consulter [la référence moteur](docs/integration/engine-baseline.md) et [le plan maître](docs/MASTER.md).

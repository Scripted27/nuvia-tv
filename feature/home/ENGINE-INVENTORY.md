# NUV-AMA-001 — inventaire moteur et API manquantes

Base : `foundation/muses-bootstrap` `223cc65` (PR #1, non fusionnée).
Moteur lu : `Scripted27/nuvia-design` branche `feat/core-contracts-prototype`,
tête `6658ddc`. Aucune API inventée, aucun moteur parallèle.

## Composants et contrats moteur réellement utilisés

| API réelle | Module | Usage |
|---|---|---|
| `EngineTheme` | home/apps/settings (previews) | thème source de vérité |
| `EngineText` | home/apps/settings | textes avec contraste moteur |
| `EnginePanel` | home/apps/settings | panneaux états et mise à jour |
| `HeroBanner` + `HeroContentState`/`HeroItem`/`HeroAction` | home | héros, artwork fourni par l'appelant |
| `EngineCustomizationPanel` | settings | apparence, palette, typo, onglets, menus |
| `DesignTokens`, `ThemeAppearanceTokens`, `TypographyCustomizationTokens`, `TabPresentationTokens`, `MenuPresentationTokens`, `ColorPalettes` | settings/home/apps | tokens, aucune valeur graphique locale concurrente |

Accès uniquement via `:design:bridge` (responsabilité architecte), qui doit
exposer `engine-core` et `engine-ui` en `api`. Les écrans importent les API
réelles du moteur ; aucun contrat de bridge n'a été inventé ici.

## API moteur manquantes ou à confirmer (besoins Pistache / architecte)

1. Carte/tuile d'application focalisable du moteur (état focus, échelle, bordure) :
   aujourd'hui tuile Compose locale minimale dans home/apps, à remplacer.
2. Bouton TV du moteur (focus D-pad, état pressé) : boutons locaux minimaux.
3. Rangée/grille TV du moteur avec restauration de focus intégrée
   (`TabViewportMemory` existe pour les onglets, pas pour rangées/grilles d'apps).
4. Indicateur de chargement et états vide/erreur du moteur.
5. Barre d'onglets déjà disponible (`EngineTabBar`) mais non branchée ici :
   la composition des onglets appartient à l'hôte (`app/**`, hors périmètre).
6. Icônes/bannières d'applications : fournies par la plateforme via le
   paramètre `appArtwork`, aucun chargeur inventé.
7. Persistance favoris/thème : contrats métier Noisette, écrans sans état durable.
8. Écran de mise à jour Lumo : seul l'état visuel `UpdateUiState` est préparé,
   aucune logique réseau/téléchargement/installation dans settings.

## Intégration requise hors périmètre (architecte/intégrateur)

- Inclure `:feature:home`, `:feature:apps`, `:feature:settings` dans
  `settings.gradle.kts`.
- Fournir `:design:bridge` épinglant un SHA moteur approuvé.
- Brancher catalogue/lancement (Noisette), favoris persistés, hôte `app/**`.
- Ajouter un job CI compilant les trois modules : le workflow actuel ne
  compile que `:core:model`, la CI de cette PR ne prouve donc pas Compose.

## Preuves locales

- Logique pure (états, focus, grille, layouts) compilée avec kotlinc et
  12 vérifications exécutées : toutes vertes.
- Tests unitaires livrés : home 5, apps 6, settings 3 (navigation/focus/états).
- Compilation Compose locale non exécutée : le daemon Gradle ne se connecte
  pas sur cette machine (TCP Java intercepté, connu) ; à prouver en CI après
  intégration des modules. Aucune performance supposée : frame/jank/PSS à
  mesurer sur MiBox après branchement de l'hôte.

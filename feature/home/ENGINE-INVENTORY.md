# NUV-AMA-001 — inventaire moteur et API manquantes

Base : `socle initial`
`223cc65b8a88034df186dcdcb8e0f970b7bccc58` (PR #1, non fusionnée).
Référence moteur provisoire (arbitrage architecte du 2027-01-01,
PIS-001/002 acceptées, non fusionnées) : `Scripted27/nuvia-design`
PR #6 du moteur, tête
`2bede668141ec60b204be9ec3e0e7319e6576ea2`, base PR #5
`b92ed7b961b46907e0c8f366682044d6b9783900`. CI tête exacte : run
`53162009079` (`engine-core`) `completed success` — ce workflow compile
`engine-core`, `engine-ui`, `demo-android`, `demo-tv` et lance les
émulateurs ; il ne compile pas ces écrans. Guide lu :
`docs/COMPOSANTS-TV.md` de la PR #6, signatures vérifiées dans
`engine-core/.../EngineFocusTokens.kt` et
`engine-ui/.../EngineTvComponents.kt`. Aucune API inventée, aucun
moteur parallèle, aucun composant graphique local restant.

## Composants et contrats moteur réellement utilisés

| API réelle | Module | Usage |
|---|---|---|
| `EngineTheme` | home/apps/settings (previews) | thème source de vérité |
| `EngineText` | home/apps/settings | textes avec contraste moteur |
| `EnginePanel` | settings | panneau section mise à jour |
| `HeroBanner` + `HeroContentState`/`HeroItem`/`HeroAction` | home | héros, artwork fourni par l'appelant |
| `EngineCustomizationPanel` | settings | apparence, palette, typo, onglets, menus |
| `EngineFocusTokens` | home/apps/settings | focus initial/restauré, échelle/contour/animation du moteur ; l'hôte peut fournir des tokens (mouvement réduit) |
| `EngineCard` (+ `EngineBadge` intégré) | home/apps | favoris et grille d'applications, badge Favori/TV, artwork hôte |
| `EngineButton` | home/apps/settings | en-tête, entrées réglages, retour, actions mise à jour |
| `EngineBadge` | settings | version de mise à jour disponible/prête |
| `EngineLoadingState`/`EngineEmptyState`/`EngineErrorState`/`EngineUnavailableState` | home/apps/settings | états chargement/vide/erreur/indisponible distincts, jamais confondus |
| `EngineMediaFrame` (slot Compose) + `EngineMediaState`/`EngineMediaSurfaceKind`/`EngineAspectRatio` | live | fenêtre Live 16:9 non focalisable autour du slot hôte, spinner chargement/tampon, badge pause (référence `f1311d8`, NUV-AMA-004 lot B) |
| `EngineThemePreview` | settings | aperçu des valeurs d'apparence courantes, sans prétendre à un flou réel |
| `DesignTokens`, `ThemeAppearanceTokens`, `TypographyCustomizationTokens`, `TabPresentationTokens`, `MenuPresentationTokens`, `ColorPalettes` | settings/home/apps | tokens, aucune valeur graphique locale concurrente |

Accès uniquement via `:design:bridge` (responsabilité architecte), qui
doit épingler la référence moteur provisoire ci-dessus et exposer
`engine-core` et `engine-ui` en `api`. Les écrans importent les API
réelles du moteur ; aucun contrat de bridge n'a été inventé ici.

## Choix d'adaptation PIS-002 et écarts exacts

1. `EngineRow`/`EngineGrid` non consommés : ils n'exposent ni état de
   défilement (`LazyListState`/`LazyGridState`), ni restauration, ni
   défilement jusqu'à l'élément mémorisé. Or le protocole de focus
   (retour HOME, désinstallation de l'entrée focalisée pendant la
   navigation) exige de défiler jusqu'à l'élément restauré, possiblement
   hors écran, avant la demande de focus. Rangée/grille restent donc des
   conteneurs paresseux locaux avec état et clés stables package+activité ;
   tout le visuel (carte, badge, focus, états) est moteur. Demande
   PIS-003 : paramètre d'état ou `focusRestorer`/index initial sur
   `EngineRow`/`EngineGrid`.
2. Focus initial moteur désarmé après premier focus : la demande
   `requestInitialFocus` se redéclenche à chaque entrée en composition ;
   sans désarmement, une carte sortie puis revenue dans la rangée/grille
   (ou les entrées réglages dans la colonne défilante) volerait le focus.
   L'écran observe `onFocusChanged` via le `modifier` et coupe la demande.
   Demande PIS-003 : demande de focus initial à usage unique, ou
   `FocusRequester`/`onFocusChanged` en paramètres de `EngineCard`/
   `EngineButton` plutôt que par `modifier`.
3. Touche Menu (favori) gérée par `onPreviewKeyEvent` sur le `modifier`
   de `EngineCard` : aucun paramètre de touche secondaire côté moteur.
   Demande PIS-003 : callback touche Menu/long-press sur la carte.
4. Réglages génériques `EngineSliderSetting`/`EngineSwitchSetting`/
   `EngineSelectionSetting` non branchés : aucun réglage curseur/booléen/
   choix propre au client n'existe encore dans settings (la
   personnalisation est le panneau moteur, la mise à jour est l'état de
   contrats qualité). En inventer un créerait une capacité fictive. À brancher dès
   qu'un vrai réglage client existe. Noté au passage :
   `EngineSelectionSetting` transmet les mêmes `focusTokens` à toutes
   ses options, donc `requestInitialFocus` y demanderait le focus pour
   chaque option.
5. Dialogue générique moteur : non livré (PIS-003 en cours). Aucun
   dialogue local créé en attendant ; les confirmations éventuelles
   (installation mise à jour) restent au système/contrats qualité.
6. Barre d'onglets `EngineTabBar` disponible mais non branchée ici :
   la composition des onglets appartient à l'hôte (`app/**`, hors
   périmètre), mémoire de position via `TabViewportMemory` côté hôte.
7. Icônes/bannières d'applications : fournies par la plateforme via
   `appArtwork`, aucun chargeur inventé.
8. Persistance favoris/thème : contrats métier couche plateforme, écrans sans
   état durable. Écran de mise à jour contrats qualité : seul l'état visuel
   `UpdateUiState` est intégré, aucune logique réseau/téléchargement/
   installation dans settings.

## Écart de dépendance plateforme (à arbitrer architecte/couche plateforme)

L'adaptateur couche plateforme `LauncherCatalogEntry(app, isTvApp, isFavourite,
favouriteRank)` et `List<DiscoveredApp>.toCatalogEntries(preferences)`
vivent dans `platform:android` (PR #4). Les modules `feature:*` ne
doivent pas dépendre de `platform:android` (dépendances orientées vers
`core:model`, moteur via `design:bridge` seulement, cf.
`docs/MASTER.md`) : l'interface n'importe donc pas ce type et aucun
changement `core:model` n'est fait ici.

Consommation retenue, sans reconstruire `isTvApp` : l'hôte (`app/**`,
seul module voyant plateforme et features) projette les entrées en
données d'écran — `LauncherApp` du contrat commun, clés favoris dans
l'ordre stocké, et `tvAppKeys` (clés package/activité des entrées TV
découvertes). `tvAppKeys = null` signifie « non fourni » : l'écran
n'affiche alors aucun libellé de type plutôt que d'affirmer un type
inconnu. Le rang favori est porté par l'ordre des clés côté home ;
apps trie alphabétiquement (écran catalogue) et marque les favoris par
badge. Si l'architecte préfère un type d'entrée commun, il doit vivre
dans `core:model` (son périmètre), pas dans `platform:android`.

## Intégration requise hors périmètre (architecte/intégrateur)

- Inclure `:feature:home`, `:feature:apps`, `:feature:settings` dans
  `settings.gradle.kts`.
- Fournir `:design:bridge` épinglant la référence provisoire PR #6
  `2bede668141ec60b204be9ec3e0e7319e6576ea2` (ou son successeur arbitré).
- Brancher catalogue/lancement/favoris (couche plateforme) via la projection
  ci-dessus, hôte `app/**`, état mise à jour (contrats qualité).
- Ajouter un job CI compilant les trois modules : le workflow actuel ne
  compile que `:core:model`, la CI de cette PR ne prouve donc pas Compose.

## Preuves locales (adaptation PIS-002)

- Logique pure compilée avec kotlinc et tests exécutés sous JUnit :
  23/23 verts (home 8, apps 10, settings 5), dont protocole focus
  retour HOME / désinstallation de l'entrée focalisée (milieu, dernière,
  seule) / vide-erreur-indisponible distincts / `tvAppKeys` porté sans
  invention.
- Compilation Compose exécutée hors Gradle : kotlinc + plugin Compose
  du JDK/Kotlin locaux, sources `engine-core` + `engine-ui` de la PR #6
  et `core:model` + les trois features (39 fichiers, 260 classes),
  android.jar API 37.2, Compose 1.13.1 / Material3 1.5.0 (BOM
  2026.12.00), lifecycle 2.9.4. Seuls avertissements : moteur
  (Slider déprécié, `runCatching` inutilisé). Ce n'est pas une preuve
  Gradle/AGP : le daemon Gradle reste injoignable sur cette machine
  (TCP Java intercepté, connu), à prouver en CI après intégration.
- Aucune performance supposée : frame/jank/PSS et focus réel à mesurer
  sur MiBox après branchement de l'hôte, selon le protocole PR #4.

## NUV-AMA-003 — accueil adaptatif (base architecture/adaptive-device-capabilities)

- Section Live composée par l'hôte via le slot `liveSection` de
  `HomeScreen`, affichée seulement si `DeviceCapabilities.showLive`
  (ADR : masquage total sans source utilisable, cas MiBox).
- Nouveau module préparé `feature:live` : sélecteur de sources
  actionnables, fenêtre vidéo en slot hôte, états
  chargement/déconnexion/indisponibilité/erreur, restauration du
  focus quand la fenêtre disparaît. Inclusion `settings.gradle.kts`
  et CI : architecte.
- `EngineDialog` (PIS-003, PR #7 `43f6671`) absent de la référence
  épinglée PR #6 `2bede668` : confirmation d'installation par slot
  dialogue hôte documenté dans settings, aucun dialogue local,
  aucune signature inventée. Branchement direct dès épinglage PR #7
  ou successeur arbitré.
- `EngineMediaFrame` (PIS-004) non livré dans la référence épinglée :
  libellé/état Live sous la fenêtre, pas en surimpression non
  garantie au-dessus de la surface.
- Écarts PIS-002 toujours ouverts : `EngineRow`/`EngineGrid` sans
  état/restauration, focus initial non à usage unique, pas de
  callback Menu sur `EngineCard` ; conteneurs locaux avec état,
  désarmement du focus initial et `onPreviewKeyEvent` conservés.

## Alignement NUV-AMA-003 (arbitrages 2027-01-01 19:30 CET)

- Référence plateforme canonique couche plateforme PR #7, prolongée PR #10
  `f5706418120ded3a1db3d4e62c52275ebaf99a30` ; PR #9 réserve
  comparative sans fusion. Session Live alignée par projection hôte
  (événements/restrictions/refus typés, raisons fermées), sélecteur
  `LiveSourceUi` libellé/type fin, sélection intention seule.
- Diagnostics/provisionnement alignés contrats contrats qualité PR #5/#6 :
  aperçu exact confirmé avant export explicite, consentement borné
  et révocable, retour au classique. Réglages OEM projetés avec
  qualité spécifique/repli générique et libellés honnêtes.
- Focus Live corrigé : requesters stables par id, initial jamais
  réarmé par la liste, booléen `requestFocus()` respecté,
  Visible -> Hidden émet la restauration, id/index focalisés remontés.
- `EngineMediaFrame` : API réelle moteur UI seulement quand
  stabilisée/épinglée ; slot hôte conservé, aucun cadre concurrent.
  CI intégrée 53176600784 : Home/Apps/Settings seulement, ni ces
  modifications ni Live.

## NUV-AMA-004 lot B — EngineMediaFrame consommé (référence `f1311d8`)

- `feature:live` consomme `EngineMediaFrame` variante slot Compose
  (état, description, ratio 16:9, `surfaceKind`, non focalisable,
  `onActivate=null`, `requestInitialFocus=false`, `stateMessage`)
  autour du `videoSlot` hôte ; la `Box` locale `aspectRatio` est
  supprimée. Remplace les mentions ci-dessus « non livré / seulement
  quand stabilisé », qui décrivent la référence PR #6 `2bede668`.
- Mapping pur testé `LiveSessionState.liveMediaFramePresentation()` :
  syntonisation -> `LOADING`, tampon -> `BUFFERING`, lecture ->
  `PRESENTING`, pause nommée -> `PAUSED` ; bloqué/déconnecté/erreur/
  indisponible/repos -> aucune fenêtre, aucun overlay opaque
  `IDLE`/`ERROR`/`UNAVAILABLE`, message unique hors fenêtre.
- `videoSurfaceKind` ajouté à `LiveSection` avec défaut `COMPOSE`
  (slot vu par la feature) : l'hôte déclare la surface réelle
  (ex. TvView) sans changement d'API imposé. Cadre interne actuel de
  l'hôte (`app/**`, hors périmètre) imbriqué : double spinner
  possible en chargement, simplification à l'architecte/hôte.

## NUV-AMA-005 — coordination (2027-01-01 21:25 CET)

- Base intégration `cc29412d58612d690f061dae666b95aa470adabf`
  (AMA-004 intégré, 339/339, APK 14,69 Mo selon l'architecte).
- moteur UI (moteur) : aucun composant dupliqué ; focus/surfaces/
  matériaux consommés tels quels. Demandes restantes côté moteur :
  `FocusRequester` externe et callback Menu/appui long sur
  `EngineCard`, restauration intégrée d'`EngineAnimatedVisibility`,
  profil résolu par `EngineTheme`.
- couche plateforme (plateforme) : focus remonté à l'hôte sans clic ni
  lancement (id/index favoris et Live), restauration après
  suppression/réorganisation/retour d'application portée côté
  feature, session et catalogue inchangés côté plateforme.
- contrats qualité (qualité) : états indisponibles/erreurs et descriptions
  TalkBack uniques vérifiables en instrumenté ; diagnostics et
  provisionnement inchangés, aucun envoi automatique.
- Architecte : câblage Gradle, CI complète et assemblage final.

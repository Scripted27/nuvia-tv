# NUV-NOI-006 — Rapport de compatibilité (couche plateforme)

Branche la branche de plateforme correspondante, PR10 brouillon empilée sur PR7
(`f3d7aed`, NUV-NOI-005), tête de départ de cette complétion `300a2a3`.
SHA final et CI tête exacte : description PR10 mise à jour après push.
Périmètre `platform/android/**` uniquement : aucun Gradle racine, aucun
contrat `core:model` modifié, aucune permission déclarée, aucune fusion.

## Implémentation de référence

```kotlin
val provider: DeviceCapabilityProvider =
    AndroidDeviceCapabilityProvider(context) // adaptateurs vérifiés optionnels
val capabilities = provider.snapshot()
// capabilities.showLive gate la navigation Live (couche interface),
// capabilities.settings = kinds réellement offerables,
// PassthroughTvViewSession.state: StateFlow<TvViewState> pilote la surface.
```

## Règles de compatibilité prouvées par tests JVM (46/46)

| Cas | Résultat | Preuve |
|---|---|---|
| Box sans service TIF | `Unsupported`, Live masqué | RawTvInputTest, provider test |
| Requête TIF refusée/échouée | `Unavailable` (raison non vide), jamais `Ready` vide | RawTvInputTest, provider test |
| Entrées présentes, aucune connectée | `Ready`, aucun autoplay, Live selon fallback vérifié seulement | existant + provider |
| Tuner sans indice explicite | kind `TUNER`, hint `UNKNOWN`, preview `UNSUPPORTED` | RawTvInputTest |
| Tuner « DVB-T2 » | hint `DVB` séparé, éligibilité inchangée | RawTvInputTest |
| Adaptateur OEM, identité exacte complète | sélection `Specific` vérifiée, fallback `AVAILABLE` | registre/sélection + provider |
| Adaptateur OEM, modèle/produit/fingerprint/type différent | absent, aucun fallback, fallback `UNKNOWN` | registre exact-match |
| Menu image via affichage | `Unverified` générique, jamais offert | sélection + existant |
| Résolution intent en échec | `Unknown`, jamais « absent » | sélection + existant |
| Rafale TvView / autre entrée | vidéo confirmée seulement par l'entrée courante | cycle de vie pur |
| Refus tune | typés PR7 conservés, état `Refused` observable | cycle de vie pur |

## Matrice matérielle

Aucun adaptateur constructeur n'est déclaré vérifié à ce jour : le
registre vérifié livré est vide par défaut. Chaque entrée future exige
fabricant, modèle, produit, fingerprint, type de build, composant exact,
référence de preuve (capture/journal) et date de vérification, puis ne
s'applique qu'à cette identité exacte.

| Classe | État |
|---|---|
| MiBox MiTV-AFMU0 Android 14 API 34 | Baseline lecture seule connue ; inventaire réel sous NUV-NOI-004 après APK |
| TV HDMI / DVB-TNT, AOSP TV, projecteur, Fire TV | Non testés, aucune affirmation |

## Limites

- Tests instrumentés existants conservés, exécution boîtier restante.
- CI du dépôt : workflow sur tête exacte à relever dans la PR ; la preuve
  locale ci-dessus est kotlinc/JVM, dite telle quelle.
- Aucune permission privilégiée, aucun contournement HDCP/DRM/CAS,
  launcher et réglages OEM préservés.

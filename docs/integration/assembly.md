# État d'assemblage INT-V34

Branche : `integration/architect-v34` — [PR #19](https://github.com/Scripted27/nuvia-tv/pull/19). Socle : `850a323eac567c91c1e6d11e3cfbb2a984bdb823`.

| Lot | Référence source | État |
| --- | --- | --- |
| Moteur | `3b3a5d87fec397689c902cd1f315e4ba438fda53` | Épinglé, CI intégrée 53210286572 sur 390ba64 |
| Diagnostics | `23f2c4f3dbb3b4c686fe489171f8925b4343a5af` (PR #5) | Sources intégrées |
| Provisionnement | `d87d713e08b87e00a9ce2562275ab4c1a3f912d8` (PR #6) | Sources intégrées |
| Plateforme Android | `d197cea986e40c644979461eb3f3e31a6757c248` (PR #21) | Sources intégrées |
| Interface TV | `a4575d4c8f33460e4078097bc23b6ada10c81ca9` (PR #20, incluant #18) | Sources intégrées à `fc09cf0cdeddb30cc8f918040428dfe2d3c44435`; CI instrumentée élargie |
| Composition hôte | — | Raccordement diagnostics et consentement restant |
| Signature durable | — | Non qualifiée |
| Qualification physique | — | Non exécutée (0/13) |

Le build JVM est disponible par défaut. `-PandroidBuild=true` active la compilation Android avec le moteur adjacent au SHA exact. Une CI verte ne suffit pas à prouver la composition produit ni la continuité de mise à jour. Aucun APK debug du workflow n'est une distribution officielle.

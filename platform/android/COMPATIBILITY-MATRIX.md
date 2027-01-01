# NUV-NOI-008 — Matrice de compatibilité matérielle

Détection ≠ validation. Statuts : `CONFIRMED` (scénario exécuté sur
appareil + firmware exacts), `DETECTED` (vu par API/dump, non exercé de
bout en bout, sonde live exigée avant offre), `UNKNOWN`, `UNSUPPORTED`,
`NOT_TESTED` (aucune mesure matériel). Aucune généralisation entre
classes d'appareils. Aucun adaptateur OEM vérifié sans modèle +
firmware exacts : registre `VerifiedOemAdapterRegistry` vide par défaut.

## Profil mesuré — MiBox MiTV-AFMU0 (lecture seule, 2027-01-01)

Xiaomi MiTV-AFMU0 (`twilight`, amlogic), Android 14 API 34, fingerprint
`Xiaomi/twilight/twilight:14/UKG3.250826.001/V816.0.15.0.UZFAABX:user/release-keys`.
Relevé NUV-NOI-008 sans installation ni changement, HOME launcherx
priorité 2 inchangé, `io.nuvia.tv` 0.1.0-alpha.1 code 1, 0 permission,
AppOps vide, accessibilité `null`. Scénarios NUV-NOI-004 phase 1 :
installation Success 4,345 s, froid 1032/553 ms, chaud 105 ms,
catalogue 10 TV + 1 mobile, favori persisté, rafale 10 cycles,
logcat FATAL 0 / ANR 0.

| Capacité | Statut | Preuve |
|---|---|---|
| catalogue.discovery | CONFIRMED | catalogue réel visible, froid mesuré |
| app.launch | CONFIRMED | Paramètres premier plan, retour Nuvia |
| home.role | DETECTED | détenteur launcherx ; rôle Nuvia non pris |
| favourites.persistence | CONFIRMED | favori après force-stop (DataStore) |
| tvinput.sources | UNSUPPORTED | `tv_input` inputMap vide ; Live masqué |
| tvinput.preview | UNSUPPORTED | aucun candidat passthrough |
| settings.sources | UNKNOWN | résolution intent non exercée |
| settings.picture | UNKNOWN | aucun composant OEM vérifié |
| settings.sound | UNKNOWN | résolution intent non exercée |
| settings.projection | DETECTED | features cast_receiver/mediashell présentes |
| display.modes | DETECTED | 3840×2160/1920×1080/1280×720, 23,976–60 Hz |
| display.hdr | DETECTED | HDR type 2 (HDR10), 1000 nits annoncés, non joué |
| audio.hdmi | DETECTED | STREAM_MUSIC sur hdmi(400), formats non énumérés |
| input.remote | CONFIRMED | D-pad + appui long exécutés |
| permissions.runtime | DETECTED | 0 permission déclarée, liste runtime vide |
| appops.usage | UNKNOWN | AppOps vide, accès usage non accordé/testé |
| updates.install | DETECTED | installation neuve OK ; A→B non exécuté |

Affichage physique 3840×2160, override 1920×1080, densité 320.
Features notables : leanback, leanback_only, live_tv (logiciel, sans
source), hdmi.cec, usb.host, bluetooth_le, wifi.direct, vulkan 1.
Périphériques : télécommande Xiaomi RC, cec_input, virtual-remote.

## Profils non testés — NOT_TESTED, aucune preuve

Box Android TV générique, Google TV HDMI, Smart TV tuner DVB/TNT,
AOSP TV, vidéoprojecteur, Fire TV : les 17 capacités sont `NOT_TESTED`.
Rien n'est offert dans l'UI pour ces classes tant qu'une mesure sur
appareil + firmware exacts n'a pas produit `DETECTED`/`CONFIRMED`
avec preuve. En particulier HDMI/TNT/projecteur/Fire OS ne sont pas
déduits du profil MiBox.

## Règles d'offre, refus, révocation, disparition

- Offrable : `CONFIRMED`, ou `DETECTED` + sonde live OK au moment de
  l'offre (`offerable()` dans `CompatibilityMatrix.kt`).
- Révocation/refus : la sonde live retombe, l'offre disparaît sans
  redémarrage ; l'état matrice ne force jamais un accord.
- Disparition : capacité absente du profil = `UNKNOWN`, jamais offerte,
  jamais traitée comme vide valide.
- Adaptateur OEM : exact modèle + produit + fingerprint + type de
  build + composant + preuve + date, sinon inexistant pour l'appareil.

Code : `platform/android/.../oem/CompatibilityMatrix.kt`, tests
`CompatibilityMatrixTest` (refus sans preuve, NOT_TESTED jamais
offert, révocation, disparition, registre vide).

# NUV-LUM-007 — Raccordement Android (INT-V34 étape 03)

Base : `integration/android-foundation`
`850a323eac567c91c1e6d11e3cfbb2a984bdb823`. Branche :
la branche de plateforme correspondante. Périmètre : `platform/android/**`
uniquement. Aucune fusion, aucune modification de `main`, aucun nouveau
module, aucun Gradle racine touché.

## Prérequis d'intégration (étape 02 avant 03)

Les contrats consommés ici sont ceux de contrats qualité, têtes exactes vérifiées :

- PR n°5 diagnostics `23f2c4f3dbb3b4c686fe489171f8925b4343a5af`
  (`LogcatPlanner.planForCollect` / `collectLogcat`, erreurs typées
  `PERMISSION_CHECK_FAILED`, `PERMISSION_REVOKED_DURING_COLLECTION`,
  `COLLECTION_FAILED`).
- PR n°6 provisionnement `d87d713e08b87e00a9ce2562275ab4c1a3f912d8`
  (`ConsentStore`, `StoredConsent`, `ConsentLoadResult`,
  `ProvisioningFlow.executeStoredOnce`).

Ces contrats ne sont pas encore dans la base `850a323e` : la branche
compile dès que l'architecte a intégré les étapes 01-02 (PIS-007 puis
politiques LUM-007), conformément à l'ordre INT-V34. Preuve locale :
compilation kotlinc ciblée des fichiers plateforme et des tests contre
les sources exactes des deux têtes ci-dessus et `android.jar` API 36,
tests JVM exécutés (voir rapport de livraison). La CI de PR
(`Core model`) ne compile pas le module Android ; la preuve complète
reste la CI `Android integration` sur la tête assemblée par l'architecte.

## Fourni par couche plateforme

- `diagnostics/AndroidLogcatProvider.kt` : fournisseur réel derrière
  `LogcatPlanner`. `READ_LOGS` vérifié effectivement par
  `checkSelfPermission` à chaque collecte, avant et après un dump
  complet ; jamais DataStore, cache, statut système, historique ou
  manifeste. Révocation ou erreur pendant la collecte : lignes complètes
  écartées, repli journaux du propre processus, erreur typée du contrat.
  Dump `logcat -d` borné (4 000 lignes brutes, délai 10 s), mode propre
  épinglé `--pid`. Aucune ligne brute journalisée par le fournisseur ;
  filtrage et bornes restent dans le contrat diagnostics.
- `provisioning/DataStoreConsentStore.kt` : implémentation
  Android/DataStore de `ConsentStore`, fichier dédié
  `provisioning_consent`, enregistrement unique encodé en champs
  préfixés par longueur, écrit en une seule édition atomique.
  `Absent` / `Corrupt` / `Unreadable` distingués (`CorruptionException`
  DataStore et décodage strict = `Corrupt`, autre échec d'E/S =
  `Unreadable`), aucun consentement inventé, aucun contenu sensible
  journalisé. La validité (appareil, opération, périmètre, 30 jours,
  révocation) reste entièrement dans le contrat de contrats qualité.
- Dépendances `platform/android/build.gradle.kts` vers
  `:feature:diagnostics` et `:feature:provisioning` (Kotlin pur, déjà
  inclus dans `settings.gradle.kts`, aucun cycle).
- Tests JVM négatifs : permission absente (statut système sans effet),
  erreur de vérification avant/après, révocation pendant collecte,
  échec de collecte complète, revérification à chaque plan ; consentement
  absent, corrompu, tronqué, octets surnuméraires, illisible,
  aller-retour exact, `clear`, valeurs à séparateurs.

## Décision laissée à l'architecte et au propriétaire

`READ_LOGS` n'est **pas déclaré** dans le manifeste plateforme.
Permission signature/privilégiée : la déclarer n'accorde rien à une
application ordinaire, et toute déclaration relève d'une décision
architecte/propriétaire documentée. En l'état, `checkSelfPermission`
rend toujours refusé sur un appareil ordinaire et la collecte reste en
`OWN_PROCESS`, ce qui est le repli sécurisé voulu. Si un canal
privilégié légitime accorde un jour le droit, le même code bascule en
collecte complète sans modification, avec revérification après dump.

## Composition restant à l'architecte (étape 05) et à couche interface (étape 04)

```kotlin
val logcat = AndroidLogcatProvider(context)
val collection = logcat.collect() // LogcatCollection typée du contrat

val consentStore: ConsentStore = DataStoreConsentStore.fromContext(context)
val record = ProvisioningFlow.executeStoredOnce(
    store = consentStore, nowMs = System.currentTimeMillis(),
    deviceId = deviceId, operation = operation,
    targetPackage = targetPackage, deviceLabel = deviceLabel,
    validatedTargets = validatedTargets, journal = journal,
) { /* action seulement si consentement relu valide */ }
```

Interface de gestion et de révocation du consentement : couche interface
(`feature:settings`). Injection dans `app` : intégration hôte. Validation
physique A2/B2 et 13 scénarios MiBox : en attente des métadonnées APK
vérifiées de contrats qualité, plan B déjà autorisé par le propriétaire.

## Révocation et raccordement hôte (revue croisée AMA-006, 23 h 13)

Côté plateforme, `DataStoreConsentStore.revokeAndClear(signal)` est le
point unique à brancher sur les callbacks hôte `onRevokeAdb` et
`onDiagnosticsConsentScopeChange` : le `ConsentRevocationSignal`
partagé est levé d'abord (une opération encore révocable en cours
s'interrompt via `ProvisioningFlow.executeRevocable`), puis
l'enregistrement DataStore est effacé, donc tout
`executeStoredOnce` suivant charge `Absent` et refuse sans appeler son
action. La révocation n'annule jamais rétroactivement une opération
déjà terminée ; le contrat de provisionnement le journalise.

Points hôte/interface hors périmètre plateforme, à prouver par
l'architecte et couche interface : `ConfirmedPreview` est interne au module
diagnostics et non fabricable depuis l'interface, l'hôte détient les
objets réels `confirm` / `exportSnapshot` ; écart d'empreinte ancien
algorithme contre `canonicalBytes` à fermer côté couche interface. La plateforme
ne produit ni ne vérifie d'empreinte d'aperçu.

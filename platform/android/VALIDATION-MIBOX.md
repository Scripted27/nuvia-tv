# Protocole de validation MiBox — NUV-NOI-003 (couche plateforme)

Protocole reproductible pour le premier APK assemble. Aucun seuil arbitraire :
on mesure et on rapporte fluidite, qualite et fonctionnement reel sur
l'appareil. Chaque scenario : etat initial note, geste, resultat attendu,
preuve (capture + logcat horodate + SHA APK), verdict OK/KO/BLOQUE.
Ne jamais cocher sans preuve sur la meme tete.

## Prealables
- Noter modele MiBox, version Android, build fingerprint, resolution/densite.
- Noter SHA exact de la branche, versionCode/versionName et SHA-256 de l'APK.
- Sauvegarde et retour arriere prepares avant tout changement HOME.
- Un seul pilote appareil a la fois, annonce en canal direct, liberation annoncee.
- Role HOME decide par l'utilisateur dans l'UI systeme, jamais force.

## 1. Demarrage a froid
Processus tue, cache catalogue present puis absent (deux passes).
Attendu : catalogue affiche (cache d'abord si present), puis catalogue frais,
favoris en tete dans l'ordre stocke, aucun ecran vide deguise en succes.
Mesurer temps avant affichage complet, rapporter sans seuil.

## 2. Demarrage a chaud / reprise
HOME depuis une application tierce, puis retour.
Attendu : re-livraison HOME recue, rafraichissement, focus restaure selon
coordination couche interface, aucun doublon de collecte des broadcasts packages.

## 3. Retour HOME depuis une app tierce
Lancer une app du catalogue, touche HOME, verifier retour launcher,
catalogue a jour, dernier lancement enregistre.

## 4. Desinstallation pendant la navigation
Desinstaller une app affichee (et une favorite) pendant que le launcher
est au premier plan, puis en arriere-plan.
Attendu : broadcast recu, catalogue rafraichi, favori elague seulement
apres catalogue frais reussi, jamais depuis le cache ; clic sur entree
disparue = NotFound + rafraichissement, pas de crash.

## 5. Changements de catalogue pendant une mise a jour
Pendant le parcours d'installation coordonne avec contrats qualité : installation,
remplacement et echec d'installation.
Attendu : retour au launcher rafraichi (onResume + broadcast), catalogue
coherent, aucune perte de favoris/preferences, erreur d'installation
rapportee par feature:updates sans bloquer le launcher hors ligne.

## 6. Conservation entre deux APK compatibles
APK A puis APK B, meme package io.nuvia.tv, signature compatible,
versionCode non inferieur, meme utilisateur.
Attendu : favoris, ordre, theme et dernier lancement relus apres
remplacement. Scenarios negatifs documentes : desinstallation, effacement
des donnees, changement de signature ou d'utilisateur peuvent perdre les
donnees ; aucune sauvegarde externe inventee.

## 7. Rafraichissements concurrents
Declencher en rafale : resumes repetes, touche HOME, broadcasts packages
(install/desinstall rapides).
Risque identifie a la lecture du code (tete e8c63dd) : refresh() lance une
coroutine par appel sans annulation ni garde de generation ; un
rafraichissement ancien plus lent peut ecraser un resultat plus recent
(affichage, cache, elagage des favoris sur catalogue perime).
Correction appliquee apres feu vert direct d'Imad le 2027-01-01 a 17:05
Europe/Paris : un seul job de rafraichissement annule a chaque nouvel
appel, garde de generation RefreshGate, seul le dernier resultat applique
show/store/prune, controle de la garde a l'interieur meme des edits
DataStore cache et favoris, annulation propagee par discovered() au lieu
d'etre avalee par runCatching, catalogue inaccessible jamais interprete
comme vide et aucun elagage sur ce chemin. Tests unitaires JVM de la
garde (dernier gagnant, rafale 100, invalidation, concurrence 8 fils) ;
rafale instrumentee sur boitier encore a executer apres assemblage.
Attendu apres correction : etat final = catalogue le plus recent, aucun
elagage sur donnees perimees, aucun crash.

## 8. Aucun elagage incorrect depuis le cache
Catalogue frais en echec (Unavailable) avec cache present.
Attendu : cache affiche, favoris intacts, elagage uniquement sur catalogue
frais reussi.

## Coordination
- contrats qualité : parcours d'installation, verification taille/SHA-256/signature via
  InstalledAppInfoProvider, REQUEST_INSTALL_PACKAGES non autorisee a ce
  stade par l'architecte.
- couche interface : restauration du focus apres retour HOME, desinstallation de
  l'entree focalisee, affichage des etats vide/erreur/indisponible.

## Preuves restantes apres assemblage du premier APK
- Execution des tests instrumentes platform et hote sur boitier.
- Cycle reel installation/remplacement avec un second APK signe.
- Validation MiBox complete des scenarios 1 a 8 sur la tete assemblee.
- Mesures fluidite/demarrage/memoire rapportees, sans seuil invente.
- Role HOME effectif sur MiBox et retour arriere prouves.

## Materiel exact et commandes (a confirmer par getprop a chaque passe)

- Boitier : MiBox MiTV-AFMU0, Android 14 (API 34 attendu, a confirmer par
  `ro.build.version.sdk` ci-dessous, jamais suppose dans le verdict).
- Aucune performance n'est annoncee dans ce protocole : les temps et
  compteurs releves sont rapportes tels quels, sans seuil.

```sh
# Identification exacte de l'appareil et de l'APK teste
adb shell getprop ro.product.model            # attendu : MiTV-AFMU0
adb shell getprop ro.build.version.release    # attendu : 14
adb shell getprop ro.build.version.sdk        # API reelle relevee
adb shell getprop ro.build.fingerprint
adb shell wm size; adb shell wm density
adb shell dumpsys package io.nuvia.tv | grep -E 'versionCode|versionName|firstInstallTime|lastUpdateTime'
sha256sum Nuvia.apk                            # cote poste, avant installation

# Role HOME actuel et retour arriere
adb shell cmd role get-role-holders android.app.role.HOME
adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME

# Froid : processus tue puis relance HOME ; chaud : HOME depuis une app tierce
adb shell am force-stop io.nuvia.tv
adb shell monkey -p io.nuvia.tv -c android.intent.category.HOME 1
adb shell input keyevent KEYCODE_HOME

# Remplacement APK compatible (meme package, signature compatible,
# versionCode non inferieur) : donnees conservees a prouver, pas supposees
adb install -r Nuvia.apk
adb shell dumpsys package io.nuvia.tv | grep -E 'versionCode|lastUpdateTime'

# Journaux horodates de la passe (capture + logcat joints au verdict)
adb logcat -c
adb logcat -v threadtime --pid=$(adb shell pidof io.nuvia.tv) > logcat-mibox.txt
adb exec-out screencap -p > capture-mibox.png
```

## Resultats a renseigner (une ligne par scenario, meme tete)

| Scenario | SHA branche | SHA-256 APK | Modele/API releves | Commandes | Journal/capture | Resultat releve | Verdict |
|---|---|---|---|---|---|---|---|
| 1 Froid cache present | | | | | | | |
| 1 Froid cache absent | | | | | | | |
| 2 Chaud / reprise | | | | | | | |
| 3 Retour HOME app tierce | | | | | | | |
| 4 Desinstallation navigation | | | | | | | |
| 5 Catalogue pendant MAJ | | | | | | | |
| 6 Remplacement deux APK | | | | | | | |
| 7 Rafale rafraichissements | | | | | | | |
| 8 Inaccessible, aucun elagage | | | | | | | |
| Retour HOME apres installation | | | | | | | |

Verdict OK/KO/BLOQUE seulement avec preuve jointe sur la meme tete ;
case vide = non execute, jamais coche sur preparation.

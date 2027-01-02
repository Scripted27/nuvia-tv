# NUV-LUM-003 — Diagnostics et export sécurisé

Base proposée : socle initial 223cc65.
Branche proposée : feature/diagnostics-export. Périmètre :
feature/diagnostics/**, docs/evidence/**. Aucune fusion, aucune
dépense, aucun envoi automatique, aucune mesure inventée.

## État réel consulté

- Branche architecture/adaptive-device-capabilities à 5f6f1c0 :
  docs/adr/adaptive-devices.md et
  docs/integration/adaptive-integration.md lus. L'ADR impose :
  événements structurés locaux, aperçu, anonymisation, export
  explicite SAF ou FileProvider, aucun envoi automatique, aucun
  secret ni vidéo, journaux système seulement avec autorisation
  vérifiée. Le handoff attribue ce lot à contrats qualité et rappelle que les
  nouveaux modules exigent le câblage Gradle racine par l'architecte.
- Contrats feature/updates existants relus : même forme, Kotlin pur,
  couche plateforme consommatrice.

## Livré dans cette tranche

- feature/diagnostics, contrats purs Kotlin sans Android :
  journalisation structurée locale bornée avec compteur de pertes,
  collecte d'erreurs Nuvia, instantané matériel anonymisé par
  construction (tranches, aucun identifiant), anonymisation
  déterministe (e-mails, IP, MAC, jetons, chemins personnels,
  paramètres d'URL, clés sensibles), rétention bornée, limites
  Logcat en lignes et octets avec troncature explicite, bundle
  anonymisé à la construction, aperçu avant partage listant les
  exclusions par conception, politique d'export SAF ou FileProvider
  refusant tout export non initié par l'utilisateur ou sans aperçu
  confirmé, nom de fichier assaini.
- 16 tests de confidentialité et de politique, écrits, non exécutés
  localement : le clone local a échoué un contrôle de risque
  d'exécution du runtime, aucun code du dépôt n'a été compilé ici.
  La CI tranchera après câblage du module par l'architecte.

## Hors tranche, à coordonner

- couche plateforme, plateforme : collecte réelle, persistance locale,
  lecture Logcat bornée au processus, intents SAF et FileProvider,
  vérification réelle d'un éventuel droit élargi.
- couche interface, interface : écran diagnostics, aperçu D-pad lisible à
  distance, confirmation explicite, états vide et erreur.
- Architecte : include(":feature:diagnostics") dans le Gradle
  racine, raccordement des capacités au contrat DeviceCapabilities
  de core:model, format de sérialisation du bundle.

## Limites dites

- Aucun accès Logcat élargi n'est affirmé : extendedAccessVerified
  reste faux tant qu'aucune mesure sur appareil ne l'établit.
- L'anonymisation par motifs est une défense en profondeur, pas une
  preuve d'absence de donnée sensible dans un message libre futur ;
  les codes structurés courts restent la règle d'écriture.

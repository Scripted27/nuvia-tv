# Intégration des capacités Android TV

[Contrat de capacités](../../core/model/src/main/kotlin/io/nuvia/tv/model/DeviceCapabilities.kt) · [Décision d’architecture](../adr/adaptive-devices.md)

| Couche | Responsabilité |
| --- | --- |
| Plateforme Android | Détecter les entrées, observer les changements et libérer les sessions TvView. Une entrée détectée ne prouve pas qu’une vidéo soit disponible. |
| Moteur graphique | Afficher la surface, le focus et les états d’indisponibilité fournis par l’hôte. |
| Application | Composer les écrans, injecter les services et gérer le retour à l’accueil si la source disparaît. |
| Interface | Masquer les accès Live lorsque `showLive` est faux et restaurer le focus après une transition. |
| Diagnostics | Filtrer les données avant l’aperçu. Exiger une confirmation explicite et un consentement valide avant export. |

Le provisionnement avancé reste facultatif. Aucun accès privilégié implicite, aucune modification du lanceur constructeur et aucun envoi automatique de journaux.

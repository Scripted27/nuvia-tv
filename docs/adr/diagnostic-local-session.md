# Diagnostics locaux de rendu

Le bouton de préparation demande une autorisation explicite. Le dialogue commence sur Annuler. Le rapport contient uniquement le niveau API Android et le profil de rendu choisi. Aucun identifiant, aucune permission nouvelle, aucun journal du système et aucune collecte en arrière-plan.

L’autorisation est liée à cette session de réglages et à cette génération du rapport. Elle expire après cinq minutes. Un retrait, la sortie de l’écran ou une recréation de l’activité invalide la session. Cette décision évite de réutiliser le consentement au provisionnement ADB pour une autre finalité. Aucun consentement permanent n’est écrit.

L’aperçu canonique doit être confirmé, puis l’enregistrement armé et confirmé. L’application ouvre le sélecteur Android de création de document texte. Après retour, elle vérifie le schéma content, l’identité de l’aperçu, les octets et la validité temporelle avant écriture sur un thread d’E/S. Aucun partage FileProvider n’est proposé. Un fournisseur choisi par l’utilisateur peut synchroniser le document hors de l’appareil. Un fichier déjà enregistré reste sous le contrôle de l’utilisateur. En cas de panne du fournisseur, vérifier et supprimer tout document incomplet.

Qualification à compléter sur émulateur et sur appareil autorisé : refuser, autoriser, retirer, changer de page, dépasser cinq minutes pendant le sélecteur, annuler, simuler un fournisseur indisponible, enregistrer puis comparer octet par octet. Les tests JVM vérifient l’autorisation temporaire et les données de sortie, sans ouvrir de document réel.

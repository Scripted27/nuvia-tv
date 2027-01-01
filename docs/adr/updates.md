# ADR — Mise à jour Nuvia TV depuis GitHub
Statut : proposition à implémenter avant la première alpha.
Source officielle : https://github.com/Scripted27/nuvia-tv/releases. Ne jamais installer depuis une branche, un artefact CI temporaire ou une URL arbitraire.
## Architecture
Ajouter feature:updates (états et interface D-pad), platform:android (téléchargement et installation via API publiques), et contrats purs dans core:model. Le moteur graphique reste indépendant. Vérification manuelle et automatique configurable, hors thread UI, sans télémétrie. Le launcher reste utilisable hors ligne. Canal stable par défaut, canal alpha explicite.
## Sécurité
HTTPS, métadonnées de release versionnées avec versionCode, package io.nuvia.tv, taille et SHA-256. Vérifier le fichier téléchargé, le package, versionCode strictement supérieur et identité de signature compatible avec l'application installée avant de proposer l'installation. Refuser les redirections vers des origines non approuvées, fichiers incomplets et rétrogradations. Android effectue la validation finale. Utiliser une clé de signature durable détenue par le propriétaire, jamais dans Git. Aucun secret GitHub embarqué. Pas d'installation silencieuse, root ou contournement OEM. Utiliser PackageInstaller et consentement système, REQUEST_INSTALL_PACKAGES seulement si nécessaire et autorisé. Vérifier canRequestPackageInstalls et fournir un parcours de réglages explicite si disponible. Ne jamais désinstaller l'application pour contourner une incompatibilité de signature.
## UX
Réglages > Mise à jour : version actuelle, canal, dernière vérification, notes de version, progression, annulation, erreurs, action installer et confirmation système. Conserver les préférences et favoris via migrations testées. Ne pas interrompre la navigation ou lancer une installation automatiquement.
## Publication
APK signé installable, métadonnées et checksum dans une GitHub Release créée après validation du propriétaire. Ne pas publier automatiquement ni engager de frais. Les builds debug éphémères ne sont pas un canal de mise à jour durable.
## Tests
Version identique/ancienne/nouvelle, prerelease, hors ligne, rate limit, checksum invalide, signature/package incompatibles, annulation, stockage insuffisant, refus système, reprise après interruption, migration des préférences et navigation D-pad. Vérifier sur appareil réel autorisé avant distribution.

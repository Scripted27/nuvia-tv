# NUV-LUM-015 — qualification croisée expérimentale

Base hôte : efbbbdf72c422e43fcbd78cd9828e1b034d545d9 (PR37). Moteur candidat : 935ef32c139e1be2d811c1356c1780b20b71c7a8 (Design PR22, descendant des PR20 et PR21).

Ces modifications ne servent qu'à tester le build composite, la vérification stricte des dépendances et la navigation TV sur un moteur candidat à SHA fixe. Le pin officiel aef6fd35041a2bb116c7d3a166ce417ee5aaabac et le workflow durable restent inchangés hors de cette branche expérimentale. Ne pas fusionner cette PR ni utiliser ses APK pour distribution. Aucun secret, signature durable ou matériel physique.

Critères : succès du build Android, tests JVM et émulateur, sonde de persistance, contrôle des permissions, vérification stricte des dépendances. Les résultats restent à établir par la CI sur la tête exacte.

# NUV-SEC-001 — PGP strict (option A) : qualification et plan d'expiration

Ordre d'Imad du 2027-01-02, budget 0 €. NO GO maintenus : fusion vers
`main`, publication, installation MiBox, secrets, signature durable.
Base : candidate TV `integration/lum-016-tv-candidate` (`f9f5696`),
décision PR n°43 (`d172896`). SHA-256 jamais désactivé : les 793
empreintes épinglées sont inchangées, valeur par valeur.

## Option stricte appliquée sur cette branche

Option A de la PR n°43, la seule qui n'épingle aucune clé à provenance
non prouvée :

- `verify-signatures=true`, `key-servers enabled="false"`,
  `keyring-format=armored` dans `gradle/verification-metadata.xml`.
- 17 clés de signature `trusted-key` (14 clés primaires, 590/720
  artefacts signés) à provenance éditeur publiée et vérifiée le
  2027-01-02 : Google (clé officielle `dl.google.com`), Kotlin et
  Kotlin Libraries (page sécurité kotlinlang.org), JUnit (fichier KEYS
  du dépôt officiel), Bouncy Castle (clé Maven du dépôt officiel),
  Apache (fichiers KEYS `downloads.apache.org`). Chaque clé est
  restreinte par `<trusting group>` aux seuls groupes observés signés.
- 35 clés `ignored-key` (130/720 artefacts) : provenance serveur de
  clés seulement, UID auto-déclaré. Elles ne sont **pas** de confiance ;
  Gradle exige alors le SHA-256 épinglé, qui reste obligatoire pour les
  793 artefacts. Aucune exemption `trusted-artifacts`.
- 73 artefacts sans signature : repli SHA-256 épinglé, comme avant.
- Trousseau `gradle/verification-keyring.keys` régénéré proprement :
  export GnuPG `export-clean` des seules 14 clés primaires éditeur,
  64 394 octets en 14 blocs armored (un par clé primaire,
  format lu par Gradle), 51 paquets de signature tous émis par les clés
  elles-mêmes, 0 signature tierce de serveur de clés (vérifié par
  `gpg --list-packets`), 17/17 empreintes de signature de confiance
  présentes, y compris les 2 sous-clés Google expirées qui signent
  54 artefacts historiques signés avant expiration. L'export
  `export-minimal` a été écarté : il retire ces sous-clés expirées.
- Les `ignored-key` sont déclarées par identifiant long 64 bits,
  empreinte complète dans le `reason` : déclarées par empreinte, Gradle
  ne les apparie pas à l'émetteur de la signature et échoue en
  « missing key » serveurs désactivés (prouvé par les runs rouges
  53308966668, 53309254974, 53309489517, 53310157298, catégorie
  « missing key » seule présente).
- Preuve CI : workflow `Dependency PGP verification` (non privilégié,
  aucun secret, actions épinglées par SHA), run 53310855034 vert sur
  la tête `9d774b1` : test JVM strict et `assembleRelease` strict
  verts, build lenient de contrôle vert. La politique du script
  `verify-dependency-fingerprints.py` est mise à jour en conséquence
  (17 trusted, 35 ignored, aucun `trusted-artifacts`), test local
  4/4 vert.

## Qualification des 130 artefacts restants (35 clés)

Signature cryptographiquement valide sous la clé récupérée, lien
clé-éditeur non prouvé par une source indépendante. Qualification
requise avant tout passage en `trusted-key`, clé par clé : source
éditeur officielle publiant l'empreinte complète, ou acceptation
documentée du risque résiduel par décision explicite. Priorité par
nombre d'artefacts (17, 14, 11, 11, puis décroissant).

| Empreinte de signature | UID auto-déclaré | Artefacts | Groupes |
|---|---|---:|---|
| `04543577D6A9CC626239C50C7ECBD740FF06AEB5` | Eclipse Implementation of JAXB Project <jaxb-impl-dev@eclipse.org> | 17 | com.sun.istack,com.sun.xml.bind,com.sun.xml.bind.mvn,com.sun.xml.fastinfoset,org.glassfish.jaxb,org.jvnet.staxex |
| `A5BD02B93E7A40482EB1D66A5F69AD087600B22C` | Eric Bruneton <ebruneton@free.fr> | 14 | org.ow2.asm |
| `EE0CA873074092F806F59B65D364ABAA39A47320` | Liam Miller-Cushon (Error Prone releases) <cushon@google.com> | 11 | com.google.errorprone |
| `BDB5FA4FE719D787FB3D3197F6D4A1D411E9D1AE` | Christopher Povirk <cpovirk@google.com> | 11 | com.google.guava,com.google.j2objc |
| `C7BE5BCC9FEC15518CFDA882B0F3710FA64900E7` | �amonn McManus <eamonn@mcmanus.net> | 6 | com.google.auto.value,com.google.code.gson |
| `1A55F091AD28C07F831FA44D7905DE25C78AD456` | Protobuf Release <protobuf@googlegroups.com> | 6 | com.google.protobuf |
| `4DB1A49729B053CAF015CEE9A6ADFC93EF34893E` | Tom Denley (scarytom) <t.denley@cantab.net> | 5 | org.hamcrest |
| `694621A7227D8D5289699830ABE9F3126BB741C1` | Colin Decker <cgdecker@google.com> | 4 | com.google.guava,com.google.jimfs |
| `FA7929F83AD44C4590F6CC6815C71C0A4E0B8EDD` | Matthias Bläsing <mblaesing@doppel-helix.eu> | 4 | net.java.dev.jna |
| `DBD744ACE7ADE6AA50DD591F66B50994442D2D40` | Square Clippy <opensource@squareup.com> | 3 | com.squareup.okio |
| `19BEAB2D799C020F17C69126B16698A4ADF4D638` | Checker Framework (Official Release) <checker-framework-dev@googlegroups.com> | 3 | org.checkerframework |
| `6DD3B8C64EF75253BEB2C53AD908A43FB7EC07AC` | Eclipse Project for JAF <jaf-dev@eclipse.org> | 3 | com.sun.activation,jakarta.activation |
| `FC411CD3CB7DCB0ABC9801058118B3BCDB1A5000` | Eclipse Project for JAXB <jaxb-dev@eclipse.org> | 3 | jakarta.xml.bind |
| `475F3B8E59E6E63AA78067482C7B12F2A511E325` | Ceki Gulcu <ceki@qos.ch> | 3 | org.slf4j |
| `41CD49B4EF5876F9E9F691DABAC30622339994C4` | Chris Povirk <cpovirk@google.com> | 2 | org.jspecify |
| `7616EB882DAF57A11477AAF559A252FB1199D873` | Tagir Valeev <lany@ngs.ru> | 2 | com.google.code.findbugs |
| `4BF79B8259007B566D2FCE82296CD27F60EED12C` | Charles Lee <ckl@google.com> | 2 | com.google.crypto.tink |
| `4F8FEC6785F611D9A712EA2734918B7D3969D2F5` | Brad Corso <bcorso@google.com> | 2 | com.google.dagger |
| `7F36E793AE3252E5D9E9B98FEE9E7DC9D92FC896` | Eddie Aftandilian <eaftan@google.com> | 2 | com.google.errorprone |
| `BCC135FC7ED8214F823D73E97FE9900F412D622E` | Wouter van Oortmerssen <aardappel@gmail.com> | 2 | com.google.flatbuffers |
| `31BAE2E51D95E0F8AD9B7BCC40A3C4432BD7308C` | Michael Schierl (Maven Project Release Key) <schierlm@users.sourceforge.net> | 2 | com.googlecode.juniversalchardet |
| `1D0A8B5E77C678A7C724445ABF984B4145EA13F7` | Egor Andreevici <egor@squareup.com> | 2 | com.squareup |
| `90EE19787A7BCF6FD37A1E9180C08B1C29100955` | Jake Wharton <jakewharton@gmail.com> | 2 | com.squareup |
| `517B94F8D0A46317A28D8AB30DA8A5EC02D11EAD` | Paul Holser <pholser@alumni.rice.edu> | 2 | net.sf.jopt-simple |
| `3051D45031E13516A6E8FAFF280D66A55F5316C5` | Brian Campbell (key for signing maven artifacts) <brian.d.campbell@gmail.com> | 2 | org.bitbucket.b_c |
| `AA70C7C433D501636392EC02153E7A3C2B4E5118` | Eclipse EE4J Project <ee4j-dev@eclipse.org> | 2 | org.eclipse.ee4j |
| `5897253BEA3046AEEA95A067E93671C7272B7B3F` | Rolf Lear (JDOM) (Used to sign JDOM Packages) <jdom@tuis.net> | 2 | org.jdom |
| `2E3A1AFFE42B5F53AF19F780BCF4173966770193` | IntelliJ IDEA Sign Key <intellij-idea-sign-key-noreply@jetbrains.com> | 2 | org.jetbrains |
| `33FD4BFD33554634053D73C0C2148900BCD3C2AF` | Download <download@jetbrains.com> | 2 | org.jetbrains |
| `7440F1F7D27BAC115F953D55EB095DA7D2F6AC0E` | TensorFlow Authors <tensorflow-sonatype-authors@google.com> | 2 | org.tensorflow |
| `6F7E5ACBCD02DB60DFD232E45E1F79A7C298661E` | David P. Baker <dpb@google.com> | 1 | com.google.auto |
| `EB1B3DE71713C9EC2E87CC26EE92349AD86DE446` | Thomas Ball <tball@google.com> | 1 | com.google.j2objc |
| `8756C4F765C9AC3CB6B85D62379CE192D401AB61` | Bintray (by JFrog) <bintray@bintray.com> | 1 | org.jetbrains.kotlinx |
| `10F3C7A02ECA55E502BADCF3991EFB94DB91127D` | Antoine Mottier <gpg@mottier.xyz> | 1 | org.ow2 |
| `44FBDBBC1A00FE414F1C1873586654072EAD6677` | Joel Orlina (Sonatype, Inc.) <jorlina@sonatype.com> | 1 | org.sonatype.oss |

Total : 35 clés, 130 artefacts. Les 4 premières clés couvrent
53/130 artefacts (40,8 %) ; les 10 premières, 85/130 (65,4 %).

## Plan d'expiration daté

- **2027-01-29** : sous-clé Google `0F06FF86…A6BC6E42` expire
  (135 artefacts déjà signés avant expiration : signatures toujours
  vérifiables, aucune action sur l'historique). Successeurs déjà
  publiés dans la clé officielle Google (sous-clés 2028/2029).
  Action datée : au plus tard le **2027-01-22** (J-7), re-télécharger
  la clé officielle Google, régénérer le trousseau `export-clean`,
  vérifier que les 17 empreintes de confiance restent présentes,
  ajouter en `trusted-key` toute nouvelle sous-clé émettrice observée
  lors d'une montée de dépendance, run CI strict vert avant fusion.
- **2027-04-11** : sous-clé Kotlin `6F538074…B1127B83` expire
  (119 artefacts signés avant expiration). Action datée : au plus tard
  le **2027-03-12** (J-30), vérifier sur la page sécurité Kotlin la
  sous-clé successeur et son empreinte, même procédure de régénération
  et de preuve CI. Si aucun successeur n'est publié à cette date,
  ouvrir un point daté et ne pas épingler de clé de remplacement sans
  source éditeur.
- Règle permanente : aucune régénération silencieuse pour faire passer
  la CI ; toute nouvelle clé suit la procédure de rotation du rapport
  LUM-013 lot C (provenance éditeur, état révocation/expiration,
  restriction par groupe, test négatif, revue croisée).
- 65 artefacts signés par une clé aujourd'hui expirée, tous signés
  avant expiration, 0 après, 0 clé révoquée (audit 2027-01-02).


## Rapprochement des lots CVE et PGP (finalisation)

La CI 53320335500 sur `535e4c1` a refusé quatre fichiers lors de la résolution du classpath. Les 4 fichiers ont été téléchargés directement depuis Maven Central, leurs SHA-256 recalculés (tous concordants) et leurs signatures inspectées avec GnuPG dans un trousseau public isolé.

- `com.google.j2objc:j2objc-annotations:3.1` JAR et POM : deux GOODSIG/VALIDSIG, empreinte `C3259D20DAEC4ACE6D57CC83340B090F727518D8`, clé publique publiée et explicitement annoncée par [le projet éditeur](https://github.com/google/j2objc/blob/master/README.md#artifact-signatures). Expiration 2028-08-12. Confiance exclusivement sur cette coordonnée/version. Porte contrôlant cette portée.
- `org.jdom:jdom2:2.0.6.1` JAR et POM : empreinte `78DF98EF7F95578FD545B9A159A7C2A1BD98C013`, signatures cryptographiquement valides du 2021-12-06, clé expirée le 2023-12-06 (EXPKEYSIG et VALIDSIG). La publication indépendante de cette empreinte par l'éditeur n'a pas été établie. Pas de promotion en clé de confiance générale. Selon l'option A, deux exceptions strictement localisées à ces artefacts/version/identifiant, avec leurs SHA-256 inchangés obligatoires. `tools/verify_legacy_jdom_signatures.py` exige de nouveau les octets officiels, le SHA-256 exact, le signataire historique exact et la date dans la période de validité, rejette les signatures mauvaises/révoquées. Déconnexion des serveurs de clés Gradle, `verify-signatures=true` conservé. Cette exception n'est pas une attestation de provenance éditeur.

État XML : 810 SHA-256, 18 clés de confiance, 35 exceptions globales héritées de #47 + 2 exceptions exactes JDOM. Nouvelle qualification stricte et revue de provenance requises.

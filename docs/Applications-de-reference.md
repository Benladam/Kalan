# Applications Android comparées à Kalan 3.3

Les versions installées sur le Galaxy S25 Ultra étaient **RPV Tor VPN 1.10.0Beta** et **Fake GPS Location 130.0**. Les rubriques ci-dessous distinguent les écrans parcourus, les fonctions présentes dans les fichiers et leur équivalent utilisable dans Kalan.

## Fake GPS Location

| Fonction de référence | Ce que montre l’inspection | Dans Kalan |
| --- | --- | --- |
| Carte et destination | L’écran comporte une Google Map, une recherche, un repère, un bouton satellite, un recentrage, un favori et une commande d’activation. | Plans OpenStreetMap clair et nuit, vue aérienne IGN en France, point choisi et point effectivement reçu, ouverture Google Maps. |
| Choix du mode | La roue dentée ouvre trois possibilités, basique, avancée et combinée par défaut. Les intitulés publics ne détaillent pas tous les fournisseurs utilisés par chacun. | Choix explicite entre GPS, réseau et mode combiné. En mode combiné, Kalan utilise aussi le fournisseur fusionné lorsqu’Android le propose. |
| Mesure et cycle de vie | Le service de position déclare des fournisseurs de test. Son code renseigne coordonnées, altitude, précision, vitesse et cap et transmet la mesure à Android. Le sélecteur contient un chemin de retrait du fournisseur. | Mesure périodique, arrêt et retrait des fournisseurs, vitesse réglable, altitude facultative, précision, cap du déplacement et lecture indépendante des positions signalées. |
| Joystick | Un service distinct gère la commande flottante. Les ressources expliquent l’autorisation de superposition. L’écran d’offre montre la disponibilité du joystick dans la formule Pro. | Joystick facultatif sur téléphone et commande flottante déplaçable. Les deux sont gratuits. |
| Tracé et vitesse | Les ressources distinguent étapes, marche, voiture, segments directs, démarrage, sauvegarde et choix km/h ou mph. Elles prévoient les erreurs de calcul et les tronçons droits. | Dessin, trajets nommés, marche ou voiture avec OSRM, tracé droit, lecture, arrêt et unité au choix. Le mode droit peut être choisi manuellement en cas de panne du calculateur. |
| Recherche et favoris | L’écran et les ressources montrent recherche de lieu, saisie de coordonnées, enregistrement et nommage. | Villes hors ligne, recherche d’adresse/point d’intérêt à la demande, dictée Android, coordonnées et favoris nommés. |
| Installation, aide et offre | Parcours de prise en main, autorisations de localisation, superposition, notifications, batterie, publicité et abonnements. | Accès aux réglages Android concernés. L’application est gratuite. Aucun achat ni écran publicitaire. |

## RPV Tor VPN

| Fonction de référence | Ce que montre l’inspection | Dans Kalan |
| --- | --- | --- |
| Accueil et connexion | Connexion/déconnexion, état du réseau, connexion directe, choix des applis et onglets d’aide/configuration. | Page VPN, état de connexion et vérification HTTPS de sortie. |
| Applications | Protection de toutes les applications ou sélection, recherche, catégories navigateurs, applications système, applications propulsées par Tor et autres. | Toutes ou sélection manuelle, recherche et filtres navigateurs, système et sélection actuelle. La catégorie éditoriale des applications propulsées par Tor reste propre à l’original. |
| Circuits et trafic | Le moteur OnionMasq exporte le renouvellement global/par application et des compteurs distincts pour le trafic montant et descendant par application. Les ressources décrivent sauts, pays, avertissements et débits. | Relais par circuit, renouvellement global ou ciblé, confirmation facultative, volumes Tor globaux et volumes de charge utile TCP par UID sur la session. Les volumes se consultent à la demande. |
| Ponts et démarrage | Connexion au lancement, ponts intégrés, obfs4, Snowflake, ajout d’adresses, doublons, obtention de ponts et canaux de contact du Projet Tor. | Connexion au lancement sur Android, connexion directe, obfs4, Snowflake, lignes personnalisées et lien vers le fournisseur officiel. Aucun compte de messagerie à relier. |
| Emplacement de sortie | Les ressources documentent le pays et la sélection automatique. Le sélecteur était grisé sur l’écran observé. | Recherche à partir de la position choisie, ville ou pays du catalogue, sélection libre par Tor et contrôle de la sortie observée. La géolocalisation d’une IP reste approximative. |
| Réglages système | Service VPN Android et vignette des réglages rapides, notifications, VPN permanent, blocage sans VPN et information sur le DNS privé. | Service VPN et vignette, notifications réglables, avertissement DNS privé et ouverture du réglage Android de blocage. |
| Diagnostics et assistance | Journaux, verbosité, copie, aide embarquée, signalement, assistance, politique de confidentialité et licences. | Journaux et copie sur Android, aide propre à Kalan, confidentialité, licences et lien de signalement. Les guides et les canaux de support du Projet Tor restent les siens. |
| Apparence | L’écran parcouru propose quatre couples nom/icône. Il s’agit d’un choix sur l’écran d’accueil du téléphone. La couleur violette des captures ne prouve pas l’existence d’un sélecteur clair/sombre dans Tor VPN. | Quatre couples nom/icône propres à Kalan sur Android. Thème système, clair ou sombre sur Android et Windows, indépendamment du fond de carte. |

## Méthode et portée

- REA a interrogé les deux paquets installés via Android Debug Bridge. Les neuf APK de base et de configuration (langue, densité et architecture selon l’application) ont été inventoriés localement. Les manifestes, ressources Android et traductions françaises disponibles ont été examinés avec les outils du SDK. Les composants publicitaires et les textes communs aux bibliothèques Android ont été distingués des commandes propres à l’application.
- Ghidra 12.1.4 a importé le DEX principal de Fake GPS Location et la bibliothèque ARM64 `libonionmasq_mobile.so` de Tor VPN. Le désassemblage Dalvik confirme dans `LocationService.h` les écritures de mesure suivies de `setTestProviderLocation`. Dans la bibliothèque Tor, les exports JNI de lecture du trafic par application et de renouvellement de circuit sont identifiables. Un symbole ou un texte embarqué ne suffit pas à prouver qu’un parcours est accessible sur toutes les configurations.
- Les écrans carte et choix de mode de Fake GPS, ainsi que les écrans de configuration et d’icônes de Tor VPN, ont été lus sur le Galaxy. Les fonctions payantes ont été comparées à partir de leurs écrans de présentation, ressources et composants. Leurs scénarios d’abonnement n’ont pas été exécutés.
- Le périmètre de simulation est la localisation de test et le trafic TCP/DNS protégé sur Android. Sur Windows, il est limité à la fenêtre de navigation Kalan. La position réelle des antennes, les identifiants matériels, les données SIM, l’identité des comptes et le système de localisation global de Windows sont hors de ce périmètre.

Empreintes SHA-256 des APK de base inspectés

| Paquet | SHA-256 |
| --- | --- |
| `com.hopefactory2021.fakegpslocation` | `3438c9846b13c9344f917fc922b18c8943bd6c5931859d07fbc6a24f03b50333` |
| `org.torproject.vpn` | `ffdb42d021a9e1daf43043fae5974400835a74038e28e87e18fffa9fdf71b415` |

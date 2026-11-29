# Kalan

Kalan associe une carte de simulation GPS et Tor. Le déplacement, les trajets, le catalogue des villes et le choix des relais sont partagés dans un noyau Rust. Android utilise les API natives de localisation et de VPN. Windows utilise WebView2 pour sa fenêtre de navigation.

## Android

- Dans **Carte**, touche un point, saisis des coordonnées ou recherche une ville. Le plan et la vue Nuit affichent les noms OpenStreetMap dans la langue de Kalan (actuellement le français), puis une transcription latine disponible. OpenFreeMap fournit les données vectorielles. Si le rendu vectoriel est indisponible, Kalan utilise le fond francophone d’OSM France. La vue aérienne IGN couvre la France. Le bouton **Maps** ouvre le point dans Google Maps.
- Dans les réglages de **Position**, ouvre les options de développement et choisis Kalan comme application de position fictive. Lance la simulation. Le **pointeur** indique la destination choisie. Le bouton bleu demande la localisation au premier usage et recentre la carte sur le dernier point reçu d’Android. Le cercle indique la précision annoncée. Le point disparaît quand la mesure expire. Active **Afficher le joystick sur la carte** dans les options de localisation. **Joystick flottant** permet de piloter la simulation au-dessus des autres applications, après autorisation Android. La poignée déplace la commande et la croix la ferme.
- **Rechercher** permet aussi d’enregistrer des favoris et de dessiner un trajet. Nomme les lieux et les trajets pour les retrouver. Le tracé droit fonctionne hors ligne. Pour suivre les rues, sélectionne **À pied** ou **En voiture**, puis envoie les étapes au calculateur OSRM. La recherche d’adresse ou de point d’intérêt interroge Photon uniquement à la demande. Le catalogue de villes fonctionne hors ligne. Les commandes de vitesse proposent les km/h et les mph.
- Dans **VPN Tor**, ouvre **Configurer le VPN** pour choisir les applications, activer la connexion au lancement, utiliser un pont ou consulter les journaux. Une fois connecté, ouvre **Circuits par application** pour voir les relais employés par une application ayant émis du TCP. Le renouvellement lui attribue une nouvelle identité SOCKS pour ses futures connexions. Android peut regrouper plusieurs paquets sous un UID. Les flux sans propriétaire identifiable restent isolés et sans attribution. **Circuits actifs** donne aussi les volumes reçus et envoyés par Tor. La vignette **Kalan · Tor** est disponible dans les réglages rapides Android. Les changements de périmètre et de pont se font entre deux connexions. Le blocage sans VPN se règle dans Android. Le VPN transporte le TCP et la résolution DNS. Les autres connexions UDP sont bloquées pour les applications protégées.

## Apparence et mesures GPS

Le bouton **Thème de Kalan** se trouve dans la barre du haut. Choisis **Système**, **Clair** ou **Sombre**. Sur Android, le même panneau permet de choisir l’icône Kalan, Atlas, Nuit ou Relief. Le style Plan, Nuit ou Aérien du fond de carte se règle séparément.

Dans **Options de localisation → Mesure simulée**, indique une précision horizontale et, si nécessaire, une altitude en mètres. Effacer l’altitude retire cette valeur de la configuration. Le point bleu affiche les valeurs renvoyées par Android ou par le navigateur Kalan. En lecture de trajet sur Android, le cap suit le segment parcouru.

Dans **VPN Tor → Configurer le VPN**, la liste des applications peut être filtrée par navigateur ou par sélection. Tu peux activer une confirmation avant renouvellement. **Circuits par application → Actualiser les relais et le trafic** affiche les octets TCP envoyés et reçus pour cette application pendant la session. Les applications partageant un UID partagent aussi ce compteur.

Les fonctions observées, les différences entre les plateformes et les limites de vérification sont détaillées dans [la comparaison des deux applications Android](docs/Applications-de-reference.md).

## Windows

1. Décompresse `Kalan-Windows-x64.zip` et lance `Kalan.exe` en gardant le dossier Tor à côté. Microsoft Edge WebView2 est requis.
2. Active la position simulée dans **Carte** et connecte Tor dans **VPN Tor**.
3. Saisis une URL HTTPS et ouvre **Navigateur Kalan**. Si le site demande ta position, utilise le dialogue d’autorisation. La simulation s’applique à cette fenêtre et l’arrêt de Tor la ferme.

Sur PC, déplace le repère en cliquant sur la carte, en recherchant une ville ou en lisant un trajet. Le bouton bleu peut demander la position de Windows. Pendant une simulation, il affiche la mesure du navigateur Kalan lorsque le site ouvert a obtenu la permission de localisation. Une fenêtre fermée ou un site sans permission laisse la mesure en attente. Le joystick est disponible sur Android.

## Lecture de trajet

Ouvre **Trajets** directement sur la carte. Pendant le dessin, **Annuler l’étape** retire le dernier point. Après **Terminer**, choisis le sens de lecture. Le sens inverse conserve l’ordre des étapes dans la bibliothèque. Pendant la lecture, le bandeau indique l’étape visée. **Pause** garde la simulation GPS active à la position atteinte. **Reprendre** continue vers la même étape et **Arrêter** termine le trajet.

L’écran **VPN Tor** regroupe le mode de connexion et la ville de sortie. Sur Android, la ligne **Applications** indique la sélection configurée et donne accès à son réglage entre deux connexions.

## Sessions et trajets

Dans **Carte → Sessions**, donne un nom à la configuration affichée et choisis la règle de sortie Tor. Kalan garde sur cet appareil le repère, le zoom, le style, la vitesse et cette règle. **Appliquer** replace le repère. Si la simulation GPS est active, elle suit la nouvelle position. **Appliquer et connecter Tor** demande aussi la connexion avec la règle choisie. Une session « près du repère » ouvre le choix des sorties lorsque la ville manque au catalogue.

Dans **Rechercher**, le trajet affiche sa longueur et sa durée estimée à la vitesse de simulation. La durée suit les changements de vitesse et le calcul utilise le tracé actuellement affiché.

## Profils matériels de machine virtuelle

Dans **Matériel → Profils enregistrés**, donne un nom à un profil puis retrouve-le sur cet appareil. Le profil choisi sert au prochain lancement de la machine virtuelle.

Dans **Matériel**, **Créer un profil** génère une MAC locale unicast et un UUID SMBIOS v4. Le profil reste disponible à la réouverture de Kalan. L’export JSON sur Android passe par le sélecteur de fichiers du système. Windows l’enregistre dans le dossier `Kalan/profils` des données locales de l’application.

Sur un PC équipé de QEMU x86-64 dans le PATH, saisis le chemin d’une image ISO amorçable dans cet onglet pour démarrer avec ce profil. Le lanceur utilise un réseau virtuel isolé, un lecteur de CD virtuel et une session sans disque persistant. Pour transférer un profil exporté depuis Android, la version Windows fournit aussi `kalan-vm.exe demarrer profil.json systeme.iso`.

Le système invité peut lire la MAC sur sa propre interface réseau et l’UUID SMBIOS dans sa table DMI. Ces deux valeurs appartiennent à la VM. Pour la MAC Wi-Fi du téléphone ou du PC physique, le bouton **Ouvrir les réglages Wi-Fi** donne accès à la randomisation proposée par le système et le pilote. Les identifiants physiques comme l’IMEI ou le numéro de série du matériel gardent leurs valeurs. Le GPS et la sortie Tor se règlent dans les onglets **Carte** et **VPN Tor**.

Le workflow manuel **Vérifier le matériel virtuel de Kalan** teste sur des machines GitHub hébergées. Il exporte un profil dans l’interface Windows, lit les valeurs dans deux invités Linux et vérifie séparément la position et la sortie Tor du navigateur Kalan.

## Ville de sortie Tor

Kalan cherche une ville correspondant au repère GPS lors de la connexion. Si le catalogue propose des relais de cette ville, Kalan demande leurs empreintes à Tor. Sinon, choisis une ville, un pays ou laisse Tor sélectionner les circuits. Un pays utilise jusqu’à 128 relais de son catalogue. Déplacer le repère après la connexion conserve la sortie demandée jusqu’à la prochaine connexion.

Les villes du catalogue sont des estimations de géolocalisation IP. Un relais peut devenir indisponible. Kalan affiche séparément la ville demandée et celle observée sur une requête HTTPS de vérification. Les applications et les circuits peuvent utiliser des adresses de sortie différentes. [Tor Metrics](https://metrics.torproject.org/onionoo.html)

## Versions de référence

Les fonctions Android ont été comparées à **Tor VPN 1.10.0 Beta** et **Fake GPS Location 130.0**. Kalan fournit ses propres cartes, icônes, écrans et commandes. Le bouton d’assistance ouvre les tickets Kalan. Le répertoire officiel permet de demander des ponts supplémentaires. L’interface Google Maps externe et les services de dictée disponibles dépendent de l’appareil. Les sources Android et Windows sont maintenues ensemble sur la branche `main`. La version iOS est prévue pour plus tard.

## Construire

- **Android** · Git, Python 3.9+, JDK 17+, Android SDK 35 et Build Tools 35.0.0, NDK r27c et Rust. Lance `rustup target add aarch64-linux-android x86_64-linux-android`, renseigne `ANDROID_HOME` et `ANDROID_NDK_HOME`, puis lance `python build.py`. Le résultat se trouve dans `build/Kalan.apk`. Le script signe l’APK avec une clé locale conservée dans `~/.android/kalan-development.jks`.
- **Windows x64** · Rust MSVC, Build Tools Visual Studio, Python 3.9+ et WebView2. Lance `python tools/build_windows.py`. Le ZIP se trouve dans `build/Kalan-Windows-x64.zip`.
- **Tests** · `cargo test --locked -p kalan-core`.
- **Catalogue** · installe le module Python `maxminddb`, puis lance `python tools/refresh_catalog.py` pour actualiser les données publiques.

Les coordonnées, le dernier tracé et les favoris sont conservés localement. Les fonds de carte reçoivent la zone affichée et le bouton Maps transmet le point choisi à Google. La requête de vérification Tor est envoyée via le tunnel. Le catalogue utilise GeoNames et la base DB-IP City Lite. Les ponts publics intégrés proviennent du service Moat du projet Tor.

Les références de fonctionnalités sont Tor VPN et LocationJoystick. Les licences des composants distribués sont regroupées dans `assets/licenses/`. [Tor VPN](https://support.torproject.org/tor-vpn/) · [LocationJoystick](https://github.com/shortcuts/locationjoystick) · [Tor Android](https://github.com/guardianproject/tor-android) · [OpenStreetMap](https://www.openstreetmap.org/copyright) · [IGN](https://geoservices.ign.fr/bdortho) · [DB-IP](https://db-ip.com/) · [GeoNames](https://www.geonames.org/)

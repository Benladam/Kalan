# Kalan

Application Android gratuite pour utiliser Tor et simuler une position GPS à partir d’une carte. Les deux fonctions peuvent être activées et arrêtées indépendamment.

## Sur le téléphone

1. Dans **Carte**, toucher un lieu pour y placer le repère. Toucher les coordonnées pour les saisir au clavier. Le sélecteur en haut à gauche propose **Plan**, **Nuit** et **Aérien IGN**. Les vues Plan et Nuit utilisent OpenStreetMap. Les photographies aériennes IGN couvrent la France.
2. Ouvrir les réglages à droite de **Position**, puis **Options de développement**. Sélectionner Kalan comme application de position fictive. Revenir à la carte et toucher **Simuler cette position**. Toucher la carte ou déplacer le joystick actualise la position en cours. Relâcher le joystick immobilise le repère. **Arrêter la simulation** rétablit les fournisseurs habituels.
3. Dans les réglages de position, choisir **Marche**, **Course** ou **Véhicule**. Pendant une simulation, **Joystick flottant** permet de piloter le déplacement au-dessus d’une autre application après autorisation Android. Déplacer la petite poignée en haut pour le repositionner.
4. **Maps** ouvre le point sélectionné dans Google Maps ou dans le navigateur. Le téléchargement des fonds de carte transmet la zone affichée au fournisseur. Le bouton Maps transmet les coordonnées choisies à Google. Les tuiles disponibles sont conservées en cache. [OpenStreetMap](https://www.openstreetmap.org/copyright) · [BD ORTHO de l’IGN](https://geoservices.ign.fr/bdortho) · [Liens Google Maps](https://developers.google.com/maps/documentation/urls/get-started)
5. Ouvrir l’onglet **VPN Tor**, toucher **Connecter Tor** et accepter la demande Android. Attendre **Tor connecté**. Kalan utilise alors le proxy local Tor pour demander de nouvelles tuiles de carte.

Le VPN transporte le TCP par Tor. Le moteur du tunnel traite les requêtes DNS ordinaires et transmet les noms à Tor. L’UDP général, notamment QUIC, ne passe pas. Android autorise un VPN actif par profil. Le choix des coordonnées et celui du relais de sortie Tor sont indépendants.

## Construire l’APK

Installer Python 3.9 ou ultérieur, un JDK 17 ou ultérieur, la plateforme Android SDK 35 et les Build Tools 35.0.0. Définir `ANDROID_HOME` pour pointer vers le SDK puis lancer `python build.py` depuis ce répertoire. Le script télécharge les deux bibliothèques natives, vérifie leurs SHA-256, compile les sources Java et vérifie la signature du fichier `build/Kalan.apk`. Les options `--platform`, `--tools` et `--cache` permettent d’utiliser des emplacements explicites.

La compilation crée une clé de développement locale dans `~/.android/kalan-development.jks`. Conserver celle utilisée pour installer des mises à jour sur le même téléphone. L’APK cible les architectures arm64-v8a et x86_64 à partir d’Android 10.

L’interface, le service VPN et le fournisseur de position sont dans `src/`. Le moteur Tor Android 0.4.9.17 provient de Guardian Project. Le tunnel Hev est distribué dans hevtunnel 1.0.1. Les licences tierces sont incluses dans `assets/licenses/` et dans l’APK. [Tor Android](https://github.com/guardianproject/tor-android) · [Hev SOCKS5 Tunnel](https://github.com/heiher/hev-socks5-tunnel) · [Paquet Android Hev](https://central.sonatype.com/artifact/com.zaneschepke/hevtunnel/1.0.1)

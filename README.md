<img src="docs/icone.svg" alt="" width="96">

# Cubissimo pour Android

Chronomètre Android pour Rubik's Cube connecté en Bluetooth. Il suit le cube en direct et **arrête le chrono tout seul dès que le cube est résolu**, même si la connexion saute en cours de route.

La version Linux est dans [Cubissimo-linux](https://github.com/MrP1xel/Cubissimo-linux).

| Mélange | Chrono | Temps |
|---|---|---|
| ![Mélange suivi sur téléphone](docs/capture-android-melange.png) | ![Chrono en marche](docs/capture-android-chrono.png) | ![Liste des temps en thème sombre](docs/capture-android-temps.png) |

## Fonctions

- Connexion automatique au cube, et reconnexion automatique après une coupure
- Affichage des faces en direct, en 3D ou à plat
- Mélange proposé, suivi mouvement par mouvement sur le vrai cube
- Score de mélange en direct : le chrono se débloque quand le cube est assez mélangé ([calcul](docs/MELANGE.md))
- Arrêt du chrono au centième, au moment du dernier mouvement
- Meilleur temps, moyennes de toutes les parties, des 5 et des 15 dernières (temps et coups), nombre de mouvements et vitesse
- Départ du chrono au premier mouvement, avec le bouton **Cube mélangé**
- Temps classés du meilleur au plus mauvais ; la partie finie clignote dans la liste et sa place s'affiche
- **Médailles** or, argent et bronze pour les trois meilleurs temps, et un score pour chaque partie
- **Compte en ligne** facultatif, avec un compte Google : les mêmes temps sur tous tes appareils, Linux et Android ([détails](docs/COMPTE.md))
- Pénalités +2 et DNF, sessions personnelles, thèmes clair et sombre
- Export des temps dans un fichier `.cub` ([format JSON](docs/FORMAT-CUB.md))
- Feu d'artifice quand le meilleur temps ou le record du moins de coups est battu, et **super vainqueur** quand les deux tombent dans la même partie

## Cubes compatibles

| Cube | État |
|---|---|
| Rubik's Connected X | Testé |
| Rubik's Connected, GoCube | Devrait marcher (même protocole), non testé |
| GAN, MoYu, QiYi, Giiker | Non pris en charge |

## Installation

Il faut Android 8.0 ou plus récent.

1. Télécharge le fichier `.apk` depuis la page [Releases](https://github.com/MrP1xel/Cubissimo-android/releases) sur le téléphone et ouvre-le.
2. Android demande d'autoriser l'installation depuis cette source : accepte, puis touche **Installer**.
3. Au premier lancement, autorise l'accès Bluetooth. Jusqu'à Android 11, le système demande la **position** à la place, et la localisation doit être activée : c'est sa règle pour chercher un appareil Bluetooth. Cubissimo n'utilise pas ta position.

## Utilisation

1. Ferme l'application officielle du cube : il n'accepte qu'une connexion à la fois.
2. Lance Cubissimo et tourne une face pour réveiller le cube.
3. **Cube résolu en main**, touche **Mon cube est résolu**. C'est à refaire à chaque lancement.
4. Mélange le cube, en suivant le mélange proposé ou à ta façon. Le chrono se débloque quand la jauge passe au vert, à 75 %.
5. Touche **Cube mélangé** : le chrono part tout seul au premier mouvement. Ou touche **Démarrer** pour le lancer toi-même.
6. Résous le cube : le chrono s'arrête seul.

Le gros bouton **J'ai fini** arrête le chrono à la main. Les pénalités, les sessions et la liste sont dans l'onglet **Temps** ; l'export et le thème sont dans le menu ⋮. Le cube est libéré une minute après avoir quitté l'application, ou tout de suite si tu la fermes.

Tu peux tenir le cube comme tu veux : il reconnaît ses faces à la couleur de leur centre.

### Lire la liste des temps

- **#6** : le numéro de la partie, dans l'ordre où tu les as jouées.
- **1, 2, 3** : les médailles d'or, d'argent et de bronze des trois meilleurs temps de la liste.
- **Score** : de 0 à 1000, il réunit le temps, les mouvements et le % de mélange. 60 secondes et 60 mouvements sur un cube mélangé à 100 % donnent 500. Les parties jouées avant la 1.4.0 n'en ont pas, car leur mélange n'était pas noté. Celles dont le total de mouvements n'est pas sûr non plus.
- **Moins de coups** : la partie résolue avec le moins de mouvements. Celles avec une coupure, un arrêt à la main ou un DNF ne comptent pas, car leur total n'est pas sûr.
- **Moyenne totale** : toutes les parties de la liste, sauf les DNF. Celles de 5 et de 15 portent sur les dernières parties et laissent de côté le meilleur et le plus mauvais temps. En dessous, la moyenne des coups.
- **≈** : la fin a été vue après une coupure, le vrai temps est un peu plus court.
- **75+** : une coupure a eu lieu, il manque des mouvements dans le total.

### Retrouver tes temps partout

Ouvre le menu ⋮, touche **Compte en ligne**, puis **Continuer avec Google**. Fais de même sur tes autres appareils, avec le même compte Google. Les temps de chaque appareil sont réunis, puis envoyés après chaque partie. Ton nom et ta photo s'affichent en haut de l'écran. Se déconnecter garde les temps sur l'appareil. **Supprimer le compte en ligne** efface ceux qui sont sur internet.

## En cas de problème

**Le cube se déconnecte sans arrêt.** Change sa pile. Quand elle est faible, le cube s'éteint un instant pendant qu'on le tourne. Cubissimo prévient à partir de 30 %.

**Le bouton Démarrer reste gris.** Continue à mélanger : il faut en général 14 ou 15 mouvements, sans revenir en arrière.

**Le chrono ne s'arrête pas seul.** Touche **J'ai fini**. Après une coupure, Cubissimo retrouve normalement la fin, même si tu as continué à tourner. Il n'y arrive pas si la coupure tombe dans les 8 derniers mouvements, ou si le cube a manqué plus de 6 mouvements environ pendant qu'il était éteint.

**L'image ne correspond plus au cube.** Résous-le, puis touche **Mon cube est résolu**.

**Le cube n'est pas trouvé.** Vérifie que le Bluetooth est activé et qu'aucun autre appareil (PC, tablette, autre téléphone) n'est connecté au cube.

## Tes données

Sans compte en ligne, les temps, les réglages et le journal restent dans l'espace privé de l'application. Les temps et les réglages font partie de la sauvegarde Google du téléphone, si elle est activée. Le journal s'enregistre depuis le menu ⋮.

## Développement

Application Kotlin / Jetpack Compose. Les fichiers sont dans `app/src/main/kotlin/io/github/mrp1xel/cubissimo/` :

| Fichier | Rôle |
|---|---|
| `Cube.kt` | Modèle du cube et décodage du protocole |
| `Tracker.kt` | Suivi de l'état réel malgré les coupures |
| `Scramble.kt` | Mélange proposé et son suivi |
| `Mix.kt` | Score de mélange et verrou du chrono |
| `Solver.kt` | Distance estimée jusqu'au cube résolu |
| `Session.kt` | Chrono, temps enregistrés, statistiques, export |
| `Game.kt` | Règles de l'application |
| `Account.kt`, `Google.kt` | Compte en ligne et connexion Google |
| `Cloud.kt`, `Sync.kt` | Temps en ligne et fusion entre appareils |
| `CubeLink.kt` | Liaison Bluetooth et reconnexion |
| `Screens.kt`, `Gauge.kt` | Écrans, jauge de mélange |

La logique est la même que dans la version Linux : les commentaires qui citent `src/*.py` ou `tests/*.py` renvoient à ce dépôt-là. Un changement du protocole, du suivi ou du score est à faire des deux côtés.

Le protocole du cube et la méthode de reprise après coupure sont expliqués dans [docs/PROTOCOLE.md](docs/PROTOCOLE.md).

### Compiler

Il faut un JDK 21 et le SDK Android (`ANDROID_HOME`) :

```bash
./gradlew assembleDebug
```

L'APK est créé dans `app/build/outputs/apk/debug/`.

### Tests

Aucun cube n'est nécessaire : les tests rejouent des enregistrements d'un vrai cube, rangés dans `tests/`.

```bash
./gradlew testDebugUnitTest
```

### Signature

Android n'accepte une mise à jour que si elle est signée avec la même clé. Pour que GitHub publie l'APK, ajoute deux secrets au dépôt (Settings, Secrets and variables, Actions) :

- `CUBISSIMO_KEYSTORE_BASE64` : le résultat de `base64 -w0 cubissimo.keystore`
- `CUBISSIMO_KEYSTORE_PASSWORD` : son mot de passe

Sans eux, la publication échoue. Garde une copie de la clé : si elle est perdue, il faudra désinstaller l'application, et donc perdre ses temps, pour passer à une nouvelle version.

### Publier une version

1. Change `version` dans `app/build.gradle.kts`.
2. Écris les nouveautés dans `docs/notes/`, par exemple `v1.4.1.md`.
3. Envoie le tout sur la branche `main`.

GitHub Actions lance les tests et compile l'application. Si aucune release ne porte ce numéro, il signe l'APK, crée le tag et publie. Les autres changements ne publient rien.

## Licence

Cubissimo est distribué sous [licence GPL-3.0](LICENSE) : tu peux l'utiliser, le modifier et le partager, à condition que les versions que tu distribues restent sous la même licence, avec leur code source.

---

Projet indépendant, sans lien avec les fabricants de Rubik's Cube ou de GoCube.

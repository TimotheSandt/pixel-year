# Pixel Year

Application Android pour noter chaque journée de 0 à 10, dire pourquoi, et voir l'année entière en pixels, un par jour.

Les données restent sur le téléphone, sauvegarde Android désactivée, sauf si la personne en décide autrement. Trois exceptions, coupées au départ et expliquées avant :
- « Adresses des lieux » envoie les coordonnées d'un lieu, et rien d'autre, au service d'adresses du téléphone ;
- le rapport d'une année écrit par une IA choisie par la personne. Un service en ligne, relié avec sa propre clé (Claude, Gemini, OpenAI, Mistral, OpenRouter, Ollama ou un autre au format d'OpenAI), ne reçoit rien tant qu'on ne l'a pas autorisé dans les réglages, sur une page qui montre à qui et quoi. Ensuite, les récaps lui partent seuls, une fois chacun, et « Ce qui a été envoyé » garde chaque texte mot pour mot. Changer de service ou ajouter une sorte de contenu redemande l'accord. Les chiffres, les tags et tout ce que la personne a écrit dans l'année y sont au départ, pas les villes ; chaque partie se décoche, et chaque texte se retire un par un. Jamais une photo, une adresse ni une position. « Tester » et la liste des modèles n'envoient rien du journal. « Mon app d'IA » passe par le partage d'Android. « L'IA du téléphone » n'envoie rien ;
- « Carte en ligne » demande les zones regardées à OpenFreeMap (rues) ou à EOX (image satellite), et les mots cherchés à Photon quand on touche « Chercher en ligne », avec le coin de carte à 28 km près. Ces services voient l'adresse IP. Jamais les notes, les textes, les photos ni la liste des lieux.

Internet ne sert qu'au service d'IA choisi (envoyer le texte du rapport, tester la connexion, lire la liste de ses modèles), à la carte en ligne et aux fichiers demandés par « Télécharger » : IA du téléphone chez Hugging Face, cartes détaillées chez Geofabrik, adresses chez adresse.data.gouv.fr. Rien de la personne ne part avec un téléchargement.

Adresses hors ligne, si la personne donne le fichier de son département : [Base Adresse Nationale](https://adresse.data.gouv.fr) (Licence Ouverte 2.0).

Villes hors ligne : communes françaises de [geo.api.gouv.fr](https://geo.api.gouv.fr) (Licence Ouverte), autres pays de [GeoNames](https://www.geonames.org) (CC BY 4.0), réduits à leur nom, pays, position et population.

Carte : dessinée sur le téléphone par [MapLibre Native](https://maplibre.org) (BSD 2 clauses). Relief, végétation, mers, rivières, frontières et noms de pays de [Natural Earth](https://www.naturalearthdata.com) (domaine public). Villes, quartiers et leurs autres noms de [GeoNames](https://www.geonames.org) (CC BY 4.0), communes françaises de geo.api.gouv.fr (Licence Ouverte). Cartes détaillées facultatives, téléchargées dans l'app d'un toucher chez [Geofabrik](https://download.geofabrik.de) : © les contributeurs d'[OpenStreetMap](https://www.openstreetmap.org/copyright) (ODbL).

Carte en ligne, si on l'active : rues d'[OpenFreeMap](https://openfreemap.org) [© OpenMapTiles](https://www.openmaptiles.org/) Data from [OpenStreetMap](https://www.openstreetmap.org/copyright) ; image satellite de 2016 : [EOxCloudless](https://cloudless.eox.at) by [EOX IT Services GmbH](https://eox.at) (Contains modified Copernicus Sentinel data 2016 & 2017), [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) ; recherche par [Photon](https://photon.komoot.io), de Komoot, sur les données d'OpenStreetMap.

État actuel : on peut noter sa journée, ses critères et ses moments, avec un rappel le soir. On peut aussi noter ou expliquer plusieurs jours d'un coup, en les choisissant au doigt dans l'année, et ajouter des photos et des vidéos à une journée, à un de ses moments ou à une période. Des tags sur une journée, un moment, une période ou une photo permettent de les retrouver : mis à la main, proposés d'après le texte, ou créés d'un coup par « Créer tous les tags », qui lit tout sur le téléphone et peut s'annuler. Si on l'active, l'app lit la nuit dans Santé Connect pour proposer une note de sommeil au réveil. On voit l'année en pixels, les jours mémorables, et on peut exporter ses données. Une carte montre les endroits où ces journées ont été vécues, avec leur moyenne, leurs textes et leurs photos. Cinq widgets : noter la journée, l'année, le bilan, les jours restants et le dernier jour mémorable. Un récap raconte l'année sans IA : ses mois, ses tags et ce qui va avec eux, ses catégories, ses endroits, ses moments marquants et ses images, en stories animées, ou sur une page ; si on l'autorise, une IA choisie par la personne l'écrit par défaut. Un petit récap se fait aussi à la fin de chaque mois, et un autre, depuis le début, quand on le demande. Voir [STATUS.md](STATUS.md).

## Compiler

JDK 21 et Android SDK (plateforme 37.2) nécessaires.

```bash
./gradlew :app:assembleDebug
```

L'APK est dans `app/build/outputs/apk/debug/app-debug.apk`.

## Publier une version

Fusionner `dev` dans `main`, puis créer sur `main` un tag qui correspond à `versionName` (`v1`, `v1.0` et `v1.0.0` valent tous 1.0.0) :

```bash
git fetch origin && git tag v1 origin/main && git push origin v1
```

GitHub teste, compile, signe et publie alors `pixel-year-1.0.0.apk` ([release.yml](.github/workflows/release.yml)). Avant la version suivante, augmenter `versionCode` et `versionName` dans `app/build.gradle.kts`.

## Polices

[Onest](https://github.com/googlefonts/onest), [Jersey 10](https://github.com/scfried/soft-type-jersey) et, sur la carte, [Noto Sans](https://github.com/notofonts/noto-fonts), sous licence SIL OFL 1.1. Les licences sont dans `app/src/main/assets/licenses/`.

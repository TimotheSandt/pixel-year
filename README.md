# Pixel Year

Application Android pour noter chaque journée de 0 à 10, dire pourquoi, et voir l'année entière en pixels, un par jour.

Les données restent sur le téléphone, sauvegarde Android désactivée, sauf si la personne en décide autrement. Deux exceptions, coupées au départ et expliquées avant :
- « Adresses des lieux » envoie les coordonnées d'un lieu, et rien d'autre, au service d'adresses du téléphone ;
- le rapport d'une année écrit par une IA choisie par la personne. Un service en ligne, relié avec sa propre clé (Claude, Gemini, OpenAI, Mistral, OpenRouter, Ollama ou un autre au format d'OpenAI), ne reçoit le texte que quand on touche « Envoyer », après l'avoir lu en entier. « Tester » et la liste des modèles n'envoient rien du journal. « Mon app d'IA » passe par le partage d'Android. « L'IA du téléphone » n'envoie rien.

Adresses hors ligne, si la personne donne le fichier de son département : [Base Adresse Nationale](https://adresse.data.gouv.fr) (Licence Ouverte 2.0).

Villes hors ligne : communes françaises de [geo.api.gouv.fr](https://geo.api.gouv.fr) (Licence Ouverte), autres pays de [GeoNames](https://www.geonames.org) (CC BY 4.0), réduits à leur nom, pays, position et population.

Internet sert à deux choses, jamais sans un toucher : parler au service d'IA choisi (envoyer le texte du rapport, tester la connexion, lire la liste de ses modèles), et télécharger un fichier demandé (IA du téléphone chez Hugging Face, cartes chez Geofabrik, adresses chez adresse.data.gouv.fr). Rien de la personne ne part avec un téléchargement.

Carte : dessinée sur le téléphone par [MapLibre Native](https://maplibre.org) (BSD 2 clauses). Terres, lacs et frontières de [Natural Earth](https://www.naturalearthdata.com) (domaine public). Cartes détaillées facultatives, téléchargées dans l'app d'un toucher chez [Geofabrik](https://download.geofabrik.de) : © les contributeurs d'[OpenStreetMap](https://www.openstreetmap.org/copyright) (ODbL).

État actuel : on peut noter sa journée, ses critères et ses moments, avec un rappel le soir. On peut aussi noter ou expliquer plusieurs jours d'un coup, en les choisissant au doigt dans l'année, et ajouter des photos et des vidéos à une journée, à un de ses moments ou à une période. Des tags, mis à la main ou proposés d'après le texte, permettent de les retrouver. Si on l'active, l'app lit la nuit dans Santé Connect pour proposer une note de sommeil au réveil. On voit l'année en pixels, les jours mémorables, et on peut exporter ses données. Une carte montre les endroits où ces journées ont été vécues, avec leur moyenne, leurs textes et leurs photos. Cinq widgets : noter la journée, l'année, le bilan, les jours restants et le dernier jour mémorable. Un récap raconte l'année en quelques pages, sans IA ; un rapport écrit par une IA peut s'y ajouter. Voir [STATUS.md](STATUS.md).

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

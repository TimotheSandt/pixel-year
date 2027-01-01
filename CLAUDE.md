# CLAUDE.md

**Pixel Year** (`fr.timothesandt.pixelyear`) : app Android, une note par jour de 0 à 10 et l'année en pixels. Kotlin, Jetpack Compose, Room. minSdk 26, un seul module `app/`. Usage personnel, données locales uniquement.

Lire `STATUS.md` avant de travailler : ce qui est prouvé, ce qui manque, ce qui n'est pas vérifié.

## Git
- `main` : réservée à Timothe. Ne jamais commiter ni pousser dessus.
- `dev` : intégration, uniquement par PR. Seul Timothe fusionne.
- Branches courtes `feat/`, `fix/`, `chore/`, `docs/` depuis `dev`, PR vers `dev`. Pas de jalons : petit projet.
- Commits petits : `type(ID): résumé` en français.
- Les étapes s'enchaînent sans attendre la fusion : chacune a sa branche, créée depuis la précédente, et sa PR vers `dev`. Le corps de la PR dit l'ordre de fusion. Une correction faite sur une branche est ensuite fusionnée dans les suivantes.
- Interdits : push forcé, `--no-verify`, réécriture d'historique partagé, suppression de branche non fusionnée, secrets, APK ou gros binaires.

## Revue
- Les PR sont relues par **Revuo** (GitHub App `revuo-ia`, outil de Timothe), à l'ouverture et à chaque push. Il ignore les brouillons.
- Attendre la fin de la CI et de la revue, puis trier : corriger, ou répondre avec la raison du désaccord.

## Règles de travail
- Preuve avant « fait » : fichier + test ou commande + résultat, notés dans `STATUS.md`.
- Aucun écran qui fait semblant : ce qui n'existe pas est annoncé comme tel.
- Bug : branche `fix/`, test qui échoue d'abord.
- Santé Connect : lecture du sommeil seulement. Jamais d'écriture, même pour un essai : utiliser une app de test à part. Rien de brut dans la base ni l'export.
- Internet seulement pour l'IA par API et la carte en ligne, chacune coupée au départ (accord de Timothe, 2027-01-01) : ni sauvegarde cloud, ni statistiques, ni téléchargement en avance, ni requête au démarrage ou en arrière-plan. Deux portes et pas une de plus : `online/Gateway.kt` pour le rapport, `online/MapGate.kt` pour la carte, vérifiées par `NetworkRulesTest` ; toujours HTTPS. Toute autre permission fait échouer `PrivacyTest`, `ACCESS_NETWORK_STATE` compris.
- La clé d'API ne se montre, ne s'exporte et ne se journalise jamais (`KeyVault`). Le message d'erreur d'un service non plus : il peut en recopier un bout.
- Autre exception à « rien ne sort du téléphone » : l'option « Adresses des lieux », coupée au départ. `AddressFinder` ne s'appelle que par `Places.findAddress`, qui vérifie l'accord (`PlacesTest`).

## Architecture
- `domain/` : règles en Kotlin pur. Aucun import Android, Room ou Compose.
- `data/` : base Room. Peut utiliser `domain/`, pas `ui/`.
- `reminder/` : alarme et notification du rappel ; ses règles sont dans `domain/ReminderRules.kt`.
- `sleep/` : lecture de Santé Connect derrière `SleepSource`, et question au réveil. Ses règles sont dans `domain/Sleep.kt`.
- `photo/` : lecture de la galerie derrière `PhotoLibrary`, copies privées dans `PhotoStore`. Ses règles sont dans `domain/PhotoRules.kt`.
- `place/` : position mesurée une fois derrière `Locator`, villes et adresses dans `Places`. Ses règles sont dans `domain/PlaceRules.kt` et `domain/CityIndex.kt`.
- `ui/map/` : la carte. MapLibre n'est connu que de `MapLibreSurface.kt`, de `PaintBrush.kt` et d'`OnlineTiles.kt`, derrière `MapSurface` (`app.mapSurface`, remplacée dans les tests). Les regroupements sont dans `domain/PlaceMap.kt`, la recherche dans `domain/PlaceSearch.kt`, les données dans `data/MapContent.kt`, les cartes détaillées dans `place/Regions.kt`.
- Carte en ligne : `online/OnlineMap.kt` tient l'accord, le fond choisi et la panne ; `online/MapServices.kt` nomme les trois services et la recherche, qui se changent là ; `ui/map/OnlineStyle.kt` pose les rues ou l'image sur le style hors ligne ; `ui/map/OnlineParts.kt` a tout ce qui se voit.
- `online/` : le rapport écrit par un service en ligne, et la porte de la carte. `OnlineFormat` ne connaît pas le réseau et `OnlineWriter` n'appelle `Gateway` que depuis un bouton. Un autre service se branche dans `OnlineFormat`.
- `ai/` : modèles locaux facultatifs, derrière `Embedder` (tags) et `Writer` (rapport). `ModelFile` garde et vérifie le fichier de chacun. Le classement des tags est dans `domain/TagRanking.kt`.
- `report/` : le rapport d'une année écrit par une IA. `Reports` tient le choix et la réponse à relire, `PhoneWriter` fait écrire l'IA du téléphone. À part du récap, qui marche toujours sans elle.
- `widget/` : écran d'accueil, en `RemoteViews`. Données dans `WidgetData`, images dans `WidgetImages`.
- `data/RecapStory.kt` : les phrases du récap, écrites en Kotlin parce qu'elles s'accordent. Seule exception à « textes dans `strings.xml` ».
- `ui/` : Compose. Textes dans `strings.xml`, couleurs par `PixelYearTheme.colors`, couleurs des notes par `MoodGradient`.

## Terminé
Build et lint sans avertissement (les avertissements sont des erreurs), tests ajoutés et verts, `STATUS.md` à jour.

## Commandes (vérifiées le 2026-12-30, Linux, JDK 21)
```bash
./gradlew :app:assembleDebug          # APK : app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest      # règles, base et interface (Robolectric)
./gradlew :app:lintDebug              # lint Android
./gradlew :app:testDebugUnitTest --tests '*DayRulesTest'   # une seule classe
```

## Pièges
- `local.properties` (non versionné) : `sdk.dir=/home/<user>/Android/Sdk`, ou variable `ANDROID_HOME`.
- `compileSdk` est 37.2, car Compose 1.13 exige au moins 37.1. `targetSdk` reste 37.
- AGP 9 compile Kotlin lui-même : ne pas ajouter le plugin `kotlin-android`. La version de Kotlin vient du `classpath` de `build.gradle.kts`.
- Robolectric simule l'API 36 (`robolectric.properties`), pas la 37.
- Base : tout changement d'entité demande une nouvelle version, une migration dans `data/Migrations.kt` avec un test dans `MigrationTest` et le nouveau schéma versionné dans `app/schemas/`. La CI échoue si le schéma n'est pas à jour.
- L'heure vient de `PixelYearApplication.now`, jamais de `LocalDate.now()` : les tests la remplacent.
- « Aujourd'hui » est `app.today()` (ou `app.days`), jamais `now().toLocalDate()` : la journée peut finir jusqu'à 6 h. La date du calendrier ne sert qu'au sommeil, à l'installation, au nom de l'export et à la date d'une photo montrée.
- Moments : les trier par `afterMidnight` puis par heure (`StoredDay.moments`). Ce champ se calcule par `DayEnd.isAfterMidnight`, avec l'ancien moment quand on en corrige un.
- Room répond hors du fil de l'interface : dans un test d'écran, attendre le texte avec `waitUntil`.
- Fichier d'export (`BackupFile`) : tout changement de contenu demande une nouvelle `VERSION`, et l'ancienne doit rester lisible. `org.json` convertit les types en silence : passer par ses lecteurs stricts.
- Tout nouveau code qui modifie une journée, un seuil ou une catégorie doit appeler `app.widgets.refresh()`.
- `app.quickNotes` retient les notes venues de la barre du widget, par jour. Tout code qui écrit une note globale choisie par la personne doit appeler `quickNotes.validate(date)`.
- Un moment venu du widget s'enregistre par `app.widgets.saveQuickMoment`, qui rend aussi à la journée la note d'avant les cases. Un moment de l'app passe par `journal.saveMoment`.
- Présentation d'un widget : elle dépend de sa taille, pas du modèle choisi dans la liste (`SMALL_WIDTH`). Un texte qui peut manquer de place passe par `TextFit`.
- Un `PendingIntent` de widget se distingue par son adresse, jamais par ses extras.
- Test d'écran : un champ de texte dans une fenêtre ne se stabilise jamais avec `w411dp-h891dp` sous Robolectric. Garder la taille par défaut pour ces tests.
- Mise en page de widget : seulement les vues acceptées par `RemoteViews` (pas de `Space`, `View` ni Compose). Couleurs par ressources `widget_*`, pour suivre le thème sans mise à jour.
- Alarmes : Android remplace deux `PendingIntent` qui ne diffèrent que par leurs extras. Chaque catégorie a donc sa propre adresse (`pixelyear:category/<id>`). Tout code qui change les catégories ou leurs heures appelle `app.categoryReminders.sync()`.
- Pas de Glance ni de WorkManager : ils ajoutent des permissions (`PrivacyTest` échouerait).
- Pixels collés : `glue()` décide, `PixelGrid` dit quels jours se touchent dans chaque présentation. Une nouvelle présentation de l'année doit y être ajoutée.
- Notes en entier de 0 à 100 (7,4 = 74), jamais en décimal.
- `criterion_scores.automatic` : note proposée d'après la nuit. Lire les notes d'une journée par `DayRecord.ownScores`, qui l'écarte devant celle d'un moment. Toute écriture par la personne passe par `saveDay`.
- « Catégorie » à l'écran, `criterion` dans le code. Sans ligne dans `criterion_scores`, elle n'est pas notée : ne jamais la remplir avec la note globale.
- Une catégorie peut disparaître (`deleteForever`) : un écran ou un brouillon qui garde son identifiant doit supporter qu'elle n'existe plus.
- Après toute écriture d'une période, appeler `app.onPeriodChanged(period)` : widgets et relance de la veille.
- `YearScreen` : tout état à garder d'une année à l'autre se déclare avant `loaded ?: return`, sinon il est perdu au chargement.
- La valeur d'une journée se lit par `daySummaries(records, periods)` (note globale, sinon moyenne des périodes, sinon estimation), et ses catégories par `completedDays(...)`, qui ajoutent aussi les jours couverts sans rien d'enregistré. `DayRecord.summary()` et `categoryValue()` sans `PeriodValues` ignorent les périodes. Pour proposer une note à enregistrer, utiliser `ownEstimate`, jamais une valeur venue d'une période. `DayEntity.globalScore` seul ne sert qu'à savoir si elle est close.
- Photos : toute écriture ou suppression passe par `app.photos` (`PhotoStore`), qui garde base et fichiers ensemble. Supprimer une ligne sans lui laisse un fichier, enlevé au lancement suivant par `sweep()`. Un nom de fichier lu dans une archive n'est jamais utilisé sans être validé.
- Vidéos : mêmes tables et mêmes écrans que les photos, `duration` non nul. Une vidéo est copiée telle quelle. Un original se lit par `openOriginal`, jamais par `openInputStream` : sinon Android efface le lieu, ou laisse des zéros dans une photo. `VideoReader` se remplace dans les tests (`FakeVideos`), et Robolectric annonce un téléphone plein sans `ShadowStatFs.registerStats`.
- Pas de Media3 ni ExoPlayer : ils ajoutent `ACCESS_NETWORK_STATE`. Le lecteur est celui d'Android.
- Informations d'une photo : tout vient d'un fichier étranger. Elles passent par `MediaInfo.of`, qui les borne, et se lisent par ses propriétés, qui rendent nul ce qui n'a pas de sens. Table `media_info`, sans lien : toute suppression de photo appelle `deleteOrphans()` dans la même transaction (`PhotoStore` le fait).
- `toComplete` n'est vrai que pour les photos d'avant la base version 13, ou venues d'un ancien export. Ne jamais le mettre sur une nouvelle photo.
- `PhotoFiles.reduce` sert aussi de preuve pour retrouver l'original d'une ancienne copie (`PhotoCompleter`) : changer la taille, la qualité ou la façon de réduire rendrait toutes ces recherches douteuses.
- Écrans de photos : communs aux journées et aux périodes par `PhotoSource`. Supprimer une période passe par `app.photos.removePeriod`, l'enregistrer avec des photos par `savePeriod`. Une nouvelle table de photos doit entrer dans `PhotoDao.files()`, sinon `sweep()` effacerait ses fichiers.
- Lieux : seul un enregistrement de la journée en cours en mesure un (`app.places.onNoted`), une fois, sans que rien ne l'attende. Jamais `ACCESS_BACKGROUND_LOCATION` : Android ne donne pas la position à une app fermée, donc une case du widget n'a son lieu qu'à la validation. `PlaceDao.setAutomatic` ne remplace jamais rien, et `PlaceSource.REMOVED` garde la trace d'un lieu retiré.
- Les coordonnées sont la référence. Un nom (`place_names`) vaut par la distance, une adresse (`addresses`) par `PlaceRules.spot` : ni l'un ni l'autre n'est rangé avec la note. Écrire le lieu d'une photo passe par `MediaInfoDao.save` ou `PhotoStore.readPlace`.
- `AddressFiles` : un fichier par département dans `filesDir/addresses`, au format d'`AddressIndex`. Changer ce format demande de changer `MARK` : les anciens fichiers seront ignorés, à redonner.
- `assets/places.bin` : trié par latitude, format décrit dans `CityIndex`. Le refaire demande de garder ce tri.
- Carte : MapLibre ne se sert d'Internet que si la personne a activé « Carte en ligne ». Sinon son client HTTP est `NO_NETWORK`, qui refuse tout. Sa permission de lire l'état du réseau est retirée dans le manifeste : sans `MapLibre.setConnected(...)` juste après `getInstance`, elle plante. Une mise à jour peut ajouter d'autres permissions : `PrivacyTest` le dira. Seul `OnlineTiles.connect` l'ouvre, avec le client de `MapGate`, qui refuse avant la connexion tout ce que `MapService` ne nomme pas.
- Carte en ligne : le style est écrit dans l'app, jamais lu chez le service, qui pourrait y nommer une autre adresse. `MapGate` ne laisse à MapLibre que des `MapGateException` : après une erreur de réseau ordinaire, elle réessaierait sans fin. Une panne arrête tout jusqu'à « Réessayer » ou la carte suivante.
- Carte en ligne : l'image satellite ne peut être que celle de 2016 (CC BY 4.0), les autres années ont une licence non commerciale. Les mentions des services sont obligatoires et mot pour mot. Le cache de MapLibre (`files/mbgl-offline.db`) montre les zones regardées : 30 Mo au plus, effacé quand on coupe.
- Carte : pas de code natif sous Robolectric. Un test qui ouvre la carte remplace d'abord `app.mapSurface` (`MapScreenTest`).
- Carte : la vue native meurt avec l'écran. Tout ce qu'il faut garder est dans `MapCamera` ou en `rememberSaveable`, déclaré avant le chargement.
- Carte : `MapStyle.kt` ne nomme que des fichiers du téléphone (`MapStyleTest`). Un fichier MBTiles est contrôlé par `RegionRules.boundsOf` avant d'être donné à MapLibre, qui lit ses nombres sans les vérifier.
- `assets/map/` : Natural Earth 1:10m. `relief.pmtiles` (image, clair seulement : le sombre l'assombrit au dessin) déborde exprès sur la mer, et `fond.pmtiles` (vecteurs, zooms 0 à 6) pose la vraie côte par-dessus. Jamais compressés dans l'APK (`noCompress`), car lus par morceaux. Ils se refont hors du dépôt (`essai-carte-2/scripts/`). Polices : plages de Noto Sans au format de MapLibre ; une plage absente ne gêne que ses propres lettres.
- Carte : deux points ne se regroupent que si leurs dessins se touchent (`MapRules.groups`). Le rayon vient de `MapRules.radius` et de la taille de texte, et sert à la fois au regroupement et au dessin : changer l'un sans l'autre ferait se chevaucher les points.
- `assets/recherche.bin` va avec `places.bin`, ligne à ligne : refaire l'un demande de refaire l'autre. Il ne sert qu'à chercher (`PlaceSearch`) et quitte la mémoire avec l'écran (`Places.releaseSearch`).
- Changer le lieu de plusieurs notes passe par `Places.moveAll`, qui garde de quoi annuler. Le lieu d'une photo ne se change jamais.
- Le lieu d'une note choisi ou retiré par la personne passe par `Places.choose` et `Places.remove`, jamais par `PlaceDao` seul : une journée vide resterait.
- IA : `assets/tag_vectors.bin` ne vaut que pour la révision du modèle et les phrases de `LocalAi`. Changer l'un demande de refaire l'autre (`essai-tags-ia/scripts/actif.py`, hors du dépôt) et `tag_ranking.bin` des tests. Le modèle prend 1 Go de mémoire : toujours le fermer.
- Rapport : aucune réponse d'une IA n'entre dans la base sans que la personne l'ait relue. Elle attend dans `Reports.incoming`, une par année et même après une fermeture, jamais dans un écran, qui peut exister deux fois.
- L'IA du téléphone ne reçoit jamais un texte de la personne : seulement des phrases justes de l'app, dont les nombres, dates et noms sont entre crochets (`PageFacts`). `PageCheck` refuse la page au premier mot imprévu, et l'app garde ses phrases. Elle n'écrit que les pages de `PageKind`, les seules sans erreur pendant la mesure. Ces trois fichiers (`PageFacts`, `PagePrompt`, `PageCheck`) ont été mesurés ensemble, hors du dépôt (`essai-recap-ia/v2`) : en changer un demande de refaire la mesure.
- `\b` et `\w` ne comptent pas les accents de la même façon sur Android et dans les tests : écrire les classes en toutes lettres (`PageCheck`).
- L'alias `ReceiveReport` du manifeste fait apparaître Pixel Year dans le partage des autres apps. `Reports.setWriter` l'allume seulement pour « Mon app d'IA ».
- L'APK n'a que les architectures des téléphones (`abiFilters`). Dans l'émulateur d'un PC, construire avec `-Pemulateur`, sinon l'installation est refusée. En 32 bits, ni l'IA ni la carte n'ont leur code natif : passer par `LocalAi.isSupported` et `app.mapSurface`.
- Tags : la base les retrouve par `TagRules.key` (sans accents ni majuscules). Les propositions viennent de `app.tagSource` (`TagSource`) : une autre source se branche là, sans toucher aux écrans. Dans `KeywordTags`, tout mot qui change de sens sans accent (« mère », « mer ») se cherche avec son voisin.
- Une règle « il ne reste rien » (journée ou période vide) existe en SQL à plusieurs endroits (`DELETE_EMPTY_DAY`, `PeriodDao`, `CriterionDao`, `TagDao`) et dans `PeriodRecord.hasContent` : tout nouveau contenu doit entrer dans chacune.
- Images : toujours lues hors du fil de l'interface et réduites (`PhotoFiles`), jamais en taille réelle.
- Clé de signature : la release et les APK du PC de Timothe ont la même, sa clé de debug (empreinte dans `.github/scripts/check-apk.sh`), et se remplacent sans perte. L'APK de debug de la CI a une autre clé : passer de l'un à l'autre demande de désinstaller, ce qui efface les données. Perdre ou changer cette clé aurait le même effet.
- `release.yml` : seul un tag `v*` le lance, et lui seul peut lire la clé, dans l'environnement GitHub `release`. Ne jamais ajouter la clé à `ci.yml`, qui tourne sur des PR de n'importe qui. Actions épinglées par commit, pas de cache Gradle.
- Seul Timothe crée les tags et les releases.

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
- Internet seulement pour l'IA par API, la carte en ligne (coupées au départ) et les fichiers demandés par « Télécharger », sur action de la personne (accord de Timothe, 2027-01-01) : ni sauvegarde cloud, ni statistiques, ni téléchargement en avance ou de mise à jour, ni requête au démarrage ou en arrière-plan. Seule exception : le récap par une IA en ligne part sans relecture une fois autorisé dans les réglages (« si autorisé dans les parametre oui », Timothe, 2027-01-02). Trois portes et pas une de plus : `online/Gateway.kt` pour le rapport, `online/MapGate.kt` pour la carte, `download/Fetcher.kt` pour les fichiers, limité à `huggingface.co`, `download.geofabrik.de` et `adresse.data.gouv.fr` (`DownloadRules`). `NetworkRulesTest` le vérifie ; toujours HTTPS. Toute autre permission fait échouer `PrivacyTest`, `ACCESS_NETWORK_STATE` compris.
- La clé d'API ne se montre, ne s'exporte et ne se journalise jamais (`KeyVault`). Le message d'erreur d'un service non plus : il peut en recopier un bout.
- Autre exception à « rien ne sort du téléphone » : l'option « Adresses des lieux », coupée au départ. `AddressFinder` ne s'appelle que par `Places.findAddress`, qui vérifie l'accord (`PlacesTest`).

## Architecture
- `domain/` : règles en Kotlin pur. Aucun import Android, Room ou Compose.
- `data/` : base Room. Peut utiliser `domain/`, pas `ui/`.
- `reminder/` : alarme et notification du rappel ; ses règles sont dans `domain/ReminderRules.kt`.
- `sleep/` : lecture de Santé Connect derrière `SleepSource`, et question au réveil. Ses règles sont dans `domain/Sleep.kt`.
- `photo/` : lecture de la galerie derrière `PhotoLibrary`, copies privées dans `PhotoStore`. Ses règles sont dans `domain/PhotoRules.kt`.
- `place/` : position mesurée une fois derrière `Locator`, villes et adresses dans `Places`. Ses règles sont dans `domain/PlaceRules.kt` et `domain/CityIndex.kt`.
- `ui/map/` : la carte. MapLibre n'est connu que de `MapLibreSurface.kt`, de `PaintBrush.kt` et d'`OnlineTiles.kt`, derrière `MapSurface` (`app.mapSurface`, remplacée dans les tests). Les endroits sont dans `domain/PlaceMap.kt`, les taches dans `domain/PaintSpots.kt`, la zone visible dans `domain/Zone.kt`, la recherche dans `domain/PlaceSearch.kt`, les données dans `data/MapContent.kt`, les cartes détaillées dans `place/Regions.kt`.
- Carte en ligne : `online/OnlineMap.kt` tient l'accord, le fond choisi et la panne ; `online/MapServices.kt` nomme les trois services et la recherche, qui se changent là ; `ui/map/OnlineStyle.kt` pose les rues ou l'image sur le style hors ligne ; `ui/map/OnlineParts.kt` a tout ce qui se voit.
- `online/` : les services en ligne du rapport, et la porte de la carte (`MapGate`). `Provider` est la table des fournisseurs, dont les écrans sont tirés ; `Connections` garde ceux que la personne a reliés ; `OnlineFormat` ne connaît pas le réseau ; `OnlineWriter` est seul à appeler `Gateway`, pour trois gestes : envoyer, tester, lire la liste des modèles. Un autre service : une ligne dans `Provider`, ses phrases dans `ui/ai/ProviderTexts.kt`.
- `ai/` : modèles locaux facultatifs, derrière `Embedder` (tags) et `Writer` (rapport). `ModelFile` garde et vérifie le fichier de chacun. Le classement des tags est dans `domain/TagRanking.kt`, ce qu'on en fait dans `domain/TagJudge.kt`. `TagPass` lit tout, tant que l'app est à l'écran.
- `download/` : les fichiers pris d'un toucher, par le téléchargeur d'Android (`PhoneFetcher`, aucune permission de plus). `Downloads` suit, puis donne le fichier à son `Installer` (`ModelFile`, `Regions`, `AddressFiles`), qui vérifie et range. Ce qu'on peut prendre est dans `assets/downloads/`.
- `report/` : le rapport d'une année écrit par une IA. `Reports` tient le choix, l'accord et la réponse qui attend son contrôle, `PhoneWriter` fait écrire l'IA du téléphone. À part du récap, qui marche toujours sans elle. Toute IA du rapport est une `RecapAi` (`SharedAi`, `PhoneWriter`, `OnlineWriter.ai`) : mêmes états et mêmes erreurs (`AiFailure`), même contrôle (`AnswerCheck`, par `Reports.accept`).
- `report/Recaps.kt` : les récaps qui se font seuls, leur annonce et leur liste.
- `story/` : un mois, une année ou tout, en stories, en Kotlin pur. `StoryTopics` calcule ce dont l'année peut parler (stories possibles et constats numérotés), `StoryRequest` écrit la demande, `StoryReader` lit la réponse, `StoryCheck` la contrôle, et `tell` est le SEUL point de branchement d'une réponse d'IA, quelle que soit l'IA. Seuils dans `domain/StoryRules.kt`. Écran dans `ui/story/`.
- `widget/` : écran d'accueil, en `RemoteViews`. Données dans `WidgetData`, images dans `WidgetImages`.
- `data/RecapStory.kt` et `story/StoryTopics.kt` : les phrases du récap et des stories, écrites en Kotlin parce qu'elles s'accordent. Seules exceptions à « textes dans `strings.xml` », avec la demande à l'IA.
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
- Mémorable : trois sortes, `MemorableDay`, `MemorableMoment` et `MemorablePeriod`. Une journée ne le devient jamais par un de ses moments (`DaySummary.memorableMoments` est à part de `manuallyMemorable`).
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
- Photos d'un moment : `photos.moment_id`, toujours un moment du même jour (`PhotoDao.putIn` et `PhotoStore.add` le vérifient, la base non). Un moment se corrige par `UPDATE` : le remplacer (`REPLACE`) détacherait ses photos. Dans un import, les moments s'écrivent avant les photos.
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
- Téléchargements : Android n'écrit que dans le dossier externe de l'app. `Mover` déplace ensuite par morceaux, sans jamais deux exemplaires entiers, et un rangement coupé se reprend : ne pas effacer les fichiers `.range` ni `telecharge`. L'installation attend que l'app soit ouverte (`Downloads.resume`).
- `assets/downloads/*.tsv` : tailles relevées le 2027-01-01, annoncées comme approximatives. Une carte de plus de 6 Go n'y est pas.
- Carte : MapLibre ne se sert d'Internet que si la personne a activé « Carte en ligne ». Sinon son client HTTP est `NO_NETWORK`, qui refuse tout. Sa permission de lire l'état du réseau est retirée dans le manifeste : sans `MapLibre.setConnected(...)` juste après `getInstance`, elle plante. Une mise à jour peut ajouter d'autres permissions : `PrivacyTest` le dira. Seul `OnlineTiles.connect` l'ouvre, avec le client de `MapGate`, qui refuse avant la connexion tout ce que `MapService` ne nomme pas.
- Carte en ligne : le style est écrit dans l'app, jamais lu chez le service, qui pourrait y nommer une autre adresse. `MapGate` ne laisse à MapLibre que des `MapGateException` : après une erreur de réseau ordinaire, elle réessaierait sans fin. Une panne arrête tout jusqu'à « Réessayer » ou la carte suivante.
- Carte en ligne : l'image satellite ne peut être que celle de 2016 (CC BY 4.0), les autres années ont une licence non commerciale. Les mentions des services sont obligatoires et mot pour mot. Le cache de MapLibre (`files/mbgl-offline.db`) montre les zones regardées : 30 Mo au plus, effacé quand on coupe.
- Carte : pas de code natif sous Robolectric. Un test qui ouvre la carte remplace d'abord `app.mapSurface` (`MapScreenTest`).
- Carte : la vue native meurt avec l'écran. Tout ce qu'il faut garder est dans `MapCamera` ou en `rememberSaveable`, déclaré avant le chargement.
- Carte : `MapStyle.kt` ne nomme que des fichiers du téléphone (`MapStyleTest`). Un fichier MBTiles est contrôlé par `RegionRules.boundsOf` avant d'être donné à MapLibre, qui lit ses nombres sans les vérifier.
- `assets/map/` : Natural Earth 1:10m. `relief.pmtiles` et `relief-nuit.pmtiles` (ETOPO 2022) débordent exprès sur la mer, et `fond.pmtiles` (vecteurs, zooms 0 à 6) pose la vraie côte par-dessus. Jamais compressés dans l'APK (`noCompress`), car lus par morceaux. Ils se refont hors du dépôt (`essai-carte-2/scripts/`). Polices : plages de Noto Sans au format de MapLibre ; une plage absente ne gêne que ses propres lettres.
- Carte : tout le dessin des taches se règle par les constantes de `PaintSpots`, celui des étiquettes en tête de `Quotes.kt`. `MapStyle.growing` redit à la carte la courbe de `PaintSpots.radiusAt` : rien à changer là si la formule change, sauf `zoomSteps`. L'image est posée au sol par `PaintBrush` (source d'image de MapLibre), jamais par-dessus la vue, sinon elle glisserait.
- Un moment mémorable se demande à `MomentRecord.isMemorable` (`data/MemorableDays.kt`), et nulle part ailleurs.
- Carte : les noms et les étiquettes sont placés par l'app (`NameLayout`, `QuoteLayout`), pas par MapLibre, dont les collisions laissaient des noms sous les étiquettes. Un nouveau texte sur la carte doit passer par `Obstacles`.
- `MapStyle.kt` : d'autres calques s'accrochent à `inner-borders`, `borders`, `TOWNS` et `FIRST_TEXT`. Ne pas les renommer.
- `assets/recherche.bin` va avec `places.bin`, ligne à ligne : refaire l'un demande de refaire l'autre. Il ne sert qu'à chercher (`PlaceSearch`) et quitte la mémoire avec l'écran (`Places.releaseSearch`).
- Changer le lieu de plusieurs notes passe par `Places.moveAll`, qui garde de quoi annuler. Le lieu d'une photo ne se change jamais.
- Le lieu d'une note choisi ou retiré par la personne passe par `Places.choose` et `Places.remove`, jamais par `PlaceDao` seul : une journée vide resterait.
- Tags : `DayRecord.tags` et la vue `tagged_days` réunissent ceux de la journée, de ses moments et de ses photos ; `TagDao.observe(target)` ne donne que ceux posés à cet endroit. Jours d'un tag : `YearSource.daysTagged`. Photos d'un tag : `YearSource.filesTagged`. Ne pas refaire ce calcul ailleurs.
- Tags posés : `run_id` nul veut dire « par la personne ». Tout geste d'elle passe par `TagDao.add` et `remove`, qui retiennent aussi ce qu'elle a retiré (`removalOf`). Un passage n'écrit que par `TagRunDao.record` et `settle`.
- Tags de photos : par nom de fichier, sans lien. Supprimer une photo appelle `TagDao.deleteOrphanMedia`, et la renommer `renameMedia`, dans la même transaction.
- Vues de la base (`tagged_days`, `period_media_tags`) : une migration qui recrée une table qu'elles lisent doit d'abord les supprimer, puis les recréer mot pour mot.
- `TagJudge` : ses seuils viennent d'une mesure (`essai-tags-tout/`, hors du dépôt). Changer le modèle, ses phrases, le moteur LiteRT-LM, la taille des photos ou `KeywordTags` demande de la refaire.
- `LocalAi.keepOpen` garde le modèle en mémoire : seul `TagPass` s'en sert, et `release` passe dans un `finally`.
- IA : `assets/tag_vectors.bin` ne vaut que pour la révision du modèle et les phrases de `LocalAi`. Changer l'un demande de refaire l'autre (`essai-tags-ia/scripts/actif.py`, hors du dépôt) et `tag_ranking.bin` des tests. Le modèle prend 1 Go de mémoire : toujours le fermer.
- Récap par IA : une réponse attend dans `Reports.incoming`, une par année et même après une fermeture, jamais dans un écran, qui peut exister deux fois. `Reports.settle` la contrôle et la garde seule si elle peut devenir des stories ; sinon rien ne change, et l'ancien récap reste. Il n'y a plus d'étape « Garder » (demande de Timothe, 2027-01-02).
- IA autorisée : `Reports.writer` vaut `NOBODY` tant qu'elle ne l'est pas, et c'est la seule question à poser ; `picked` n'est que le choix. En ligne, l'accord (`consent`) vaut pour une connexion, un serveur et des cases : tout autre changement le fait perdre. `Reports.ask(alone = true)` ne part qu'une fois par période, retenue avant le départ. Tout texte parti est dans `SentLog`, écrit avant l'envoi. Toute demande passe par `Reports.ask`, jamais par `ai.write` depuis un écran : c'est lui qui retient l'essai et refuse un second envoi tant qu'une réponse payée attend.
- Récap corrigé à la main : `markCorrected`, et une réponse demandée avant ne le remplace que si la personne la prend (`Settled.WAITS`). Un récap `partial` (villes pas encore lues) ne part jamais.
- Trois portées et une seule mécanique : `RecapScope` (mois, année, tout). Sa `key` nomme un récap gardé, une réponse qui attend, un essai et un envoi : ne jamais en changer la forme. Ce dont une portée parle est dans `YearTopics`, `MonthTopics` et `AllTopics` ; `topics.recap` n'a que ses données.
- Récaps tout seuls : `Recaps.check()`, à l'ouverture et au changement de jour, jamais en arrière-plan. `RecapCalendar` dit ce qui vient de finir, selon `app.today()`. L'IA ne fait seule que le dernier mois et la dernière année finis depuis qu'elle est autorisée ; « depuis le début » seulement à la demande. La notification passe par les rappels existants.
- « Voir le récap » ouvre les stories (`StoryScreen`), pas la page. Une nouvelle entrée vers le récap passe par `storiesRoute`.
- L'IA du téléphone ne reçoit jamais un texte de la personne : seulement des phrases justes de l'app, dont les nombres, dates et noms sont entre crochets (`PageFacts`). `PageCheck` refuse la page au premier mot imprévu, et l'app garde ses phrases. Elle n'écrit que les pages de `PageKind`, les seules sans erreur pendant la mesure. Ces trois fichiers (`PageFacts`, `PagePrompt`, `PageCheck`) ont été mesurés ensemble, hors du dépôt (`essai-recap-ia/v2`) : en changer un demande de refaire la mesure.
- `\b` et `\w` ne comptent pas les accents de la même façon sur Android et dans les tests : écrire les classes en toutes lettres (`PageCheck`).
- Connexions : une clé (`KeyVault`) est liée à l'identifiant de la connexion et à son serveur, porte comprise ; changer de serveur l'efface. `CLAUDE` et `COMPATIBLE` sont les identifiants des deux réglages de la PR 33 : leurs clés chiffrées n'ont pas bougé (`ConnectionsTest`).
- Une IA qui échoue ne passe jamais la main à une autre, et rien n'est renvoyé seul, sauf une fois : une réponse dont rien ne peut devenir une story est redemandée, et l'écran l'annonce et la compte avant « Envoyer » (`Price.estimate(tries = 2)`). Si l'une des deux ne dit pas ses jetons, le coût réel est un minimum (`Spent.partial`). Jamais pour une phrase refusée, une erreur, un refus, une réponse coupée, ni une forme refusée (`OnlineWriterTest`). « Essayer avec… » choisit, puis remontre le texte et le coût.
- Un envoi payant laisse une trace (`sending`, l'année et le nom du service) juste avant de partir, effacée à la réponse, à l'échec ou à l'annulation. S'il en reste une au lancement, l'écran le dit avant de laisser renvoyer.
- Rapport : `Reports.forgetIncoming` n'oublie que la réponse montrée. Un texte collé peut en cacher une autre, déjà payée.
- Prix et modèles de `Provider` : lus à la main le `PRICES_READ_ON`, jamais relevés par l'app. En changer demande de changer cette date et `price_from_app` et `report_online_cost` dans `strings.xml`. Le champ `cost` n'est lu que chez OpenRouter : ailleurs, son unité serait inconnue.
- L'alias `ReceiveReport` du manifeste fait apparaître Pixel Year dans le partage des autres apps. `Reports.setWriter` l'allume seulement pour « Mon app d'IA ».
- L'APK n'a que les architectures des téléphones (`abiFilters`). Dans l'émulateur d'un PC, construire avec `-Pemulateur`, sinon l'installation est refusée. En 32 bits, ni l'IA ni la carte n'ont leur code natif : passer par `LocalAi.isSupported` et `app.mapSurface`.
- Récap : « quels jours et quelles photos pour quel tag » ne se demande qu'à `TagLinks` (`data/TagLinks.kt`), construit sur `YearSource.daysTagged`. Un nouveau porteur de tags se branche là.
- Récap : tout écart affirmé passe par `Chance` et entre dans la même famille de comparaisons. Une nouvelle sorte de `RecapPage` qui contient un tag ou une ville ne part jamais avec les « chiffres » (`YearRecapTest`).
- Stories : nuits, lendemains et catégories qui bougent ensemble forment leur propre famille pour `Chance` (`StoryTopics.comparisons`), à part de celle du récap. Mêlées, ces quelques questions changeraient ce que la page du récap annonce selon qu'une catégorie de sommeil est choisie ou non. Toute nouvelle comparaison des stories entre dans cette famille-là.
- Demande à une IA : les numéros des constats ne valent que pour le texte envoyé. Garder avec elle `StoryRequest.keys`, et le donner à `tell` : une journée notée avant la réponse décale tout.
- Forme imposée (`StoryRequest.SCHEMA`) : seulement aux fournisseurs marqués `schema` dans `Provider`. Un modèle qui la refuse est retenu, et le prochain envoi s'en passe. Dans chaque objet, le dernier champ doit rester court, sinon Claude peut s'arrêter après la première story.
- Récap gardé : tout ce que `tell` accepte doit se relire à l'identique (`KeptAgainTest`, 6 000 réponses tirées au hasard). Une story rédigée y commence par `[texte]`. Un nouveau repère, ou un nouveau caractère qui a un sens, passe par `StoryReader.clean`.
- Citations : l'IA lit un rang (`citation:1`), le récap garde `citation:jour-…`, `moment-…` ou `periode-…`. `StoryRequest.keys` fait le lien, et se garde par année (`Reports.askedKeys`).
- Un texte que rien ne compare plus aux journées (corrigé à la main) montre sa date (`StoryData.correctedFrom`). Une phrase de l'IA du téléphone s'en va si ses chiffres ne sont plus ceux d'aujourd'hui (`withCurrentPhrases`).
- À l'écran, on dit « récap » et « récap par IA », jamais « rapport ». Le code garde `report`.
- Récap gardé : `KeptText` en montre les phrases à corriger. Ses repères ne vont jamais à l'écran. Un rapport sans repères est un ancien, lu et corrigé tel quel.
- Récap : l'ordre de la page est celui de `Part` (`ui/recap/RecapScreen.kt`), ses dessins sont dans `RecapCharts.kt`. Au retour, la page se retrouve par la clé de son morceau, pas par son rang.
- Récap : les journées ouvertes depuis un chiffre sont un `DayGroup` écrit en texte, recherché à nouveau à chaque calcul : il peut ne plus exister.
- Stories : tout ce qui nomme un tag, une ville ou un texte (`Topic`, `Finding`, `Fact`) porte son `ReportPart`, sinon il partirait sans accord (`StoryTopicsTest`). Une nouvelle `Scene` avec du texte entre aussi dans `knownOf`, sinon le contrôle refuse une phrase qui en parle.
- Récap par IA : un texte de la personne est un `Finding` comme un autre, avec `words` et une clé `mots.…`. Ce sont des données : une seule ligne, sans guillemets qui fermeraient les siens (`StoryTopics.written`). Un nom, une date ou un nombre qui en vient est permis à la story qui le cite, pas un classement (« ta meilleure journée »), que seuls les calculs peuvent dire.
- Récap par IA : ce que la personne retire (`Reports.without`) se reconnaît par la place du texte ou par ses mots. Toute nouvelle part qui recopie un texte doit passer par `StoryRequest.isSent`.
- Un texte trop long ne se coupe jamais en silence : l'écran le dit et propose. Android plante si un partage approche 1 Mo (`LONGEST_SHARED`), et Ollama coupe sans prévenir (`Spent.unread`).
- Stories : un récap gardé cite les constats par leur clé, jamais par leur numéro, qui change avec les journées. Il est relu par `tell` à chaque affichage. Ne pas renommer une clé ni un identifiant de story : d'anciens récaps les citent.
- Stories : toute animation lit `StoryClock`, jamais une animation Compose à part : sinon la pause ne l'arrête pas, et les animations coupées non plus.
- Test d'un écran de stories : `mainClock.autoAdvance = false`, sinon les stories défilent toutes seules jusqu'à la dernière ; mais `performScrollToNode` y tourne sans fin, le remettre à vrai le temps de défiler (`StoryScreenTest`).
- Tags : la base les retrouve par `TagRules.key` (sans accents ni majuscules). Les propositions viennent de `app.tagSource` (`TagSource`) : une autre source se branche là, sans toucher aux écrans. Dans `KeywordTags`, tout mot qui change de sens sans accent (« mère », « mer ») se cherche avec son voisin.
- Une règle « il ne reste rien » (journée ou période vide) existe en SQL à plusieurs endroits (`DELETE_EMPTY_DAY`, `PeriodDao`, `CriterionDao`, `TagDao`) et dans `PeriodRecord.hasContent` : tout nouveau contenu doit entrer dans chacune.
- Images : toujours lues hors du fil de l'interface et réduites (`PhotoFiles`), jamais en taille réelle.
- Clé de signature : la release et les APK du PC de Timothe ont la même, sa clé de debug (empreinte dans `.github/scripts/check-apk.sh`), et se remplacent sans perte. L'APK de debug de la CI a une autre clé : passer de l'un à l'autre demande de désinstaller, ce qui efface les données. Perdre ou changer cette clé aurait le même effet.
- `release.yml` : seul un tag `v*` le lance, et lui seul peut lire la clé, dans l'environnement GitHub `release`. Ne jamais ajouter la clé à `ci.yml`, qui tourne sur des PR de n'importe qui. Actions épinglées par commit, pas de cache Gradle.
- Seul Timothe crée les tags et les releases.

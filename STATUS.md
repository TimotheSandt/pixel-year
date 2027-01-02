# État du projet

Vérifié le 2027-01-01 sur Linux, JDK 21.

## Fait et prouvé

| Sujet | Où | Preuve |
|---|---|---|
| Clôture, estimation sans note globale | `domain/DayRules.kt` | `DayRulesTest` |
| Moyenne, plus haut et plus bas avec leurs dates | `domain/YearStats.kt` | `YearStatsTest` |
| Jours restants, grille par semaines du lundi | `domain/YearCalendar.kt` | `YearCalendarTest`, années 2000 à 2060 |
| Jours mémorables, seuils réglables | `domain/Memorable.kt` | `MemorableTest` |
| Mots et couleurs des notes, lisibilité du texte | `domain/MoodLevel.kt`, `MoodGradient.kt` | `MoodTest` |
| Base locale : journées, catégories, notes, moments ; passage des versions 1 à 4 à la 5 | `data/`, `data/Migrations.kt`, schémas dans `app/schemas/` | `DatabaseTest`, `MigrationTest` |
| Noter et corriger une journée : note, catégories, raison, étoile | `ui/day/EntryEditor.kt`, `DayScreen.kt`, `DayViewModel.kt` | `PixelYearAppTest`, `DayEditorStateTest` |
| Moments à plusieurs catégories, avec la même saisie que la journée | `ui/day/MomentScreen.kt`, `MomentViewModel.kt` | `PixelYearAppTest`, `DayEditorStateTest` |
| Clôture : l'estimation est proposée, à valider | `ui/day/ClosingScreen.kt` | `PixelYearAppTest` |
| Fin de la journée réglable, de minuit à 6 h : jour en cours, widgets, rappels, photos, moments de la nuit | `domain/DayEnd.kt`, `PixelYearApplication.today()` | `DayEndTest`, `PixelYearAppTest`, `WidgetsTest`, `RemindersTest`, `PhotoRulesTest`, `SleepWatchTest` |
| Hier non noté, changement de jour | `TodayScreen` dans `DayScreen.kt` | `PixelYearAppTest` |
| Rappel vers 21 h 30, une relance le lendemain vers 9 h | `domain/ReminderRules.kt`, `reminder/` | `ReminderRulesTest`, `RemindersTest` |
| Rappel propre à une catégorie, à son heure, qui ouvre la saisie sur elle | `domain/CategoryReminderRules.kt`, `reminder/CategoryReminders.kt` | `CategoryReminderRulesTest`, `CategoryRemindersTest`, `PixelYearAppTest` |
| Sommeil au réveil : trouver la nuit, proposer une note | `domain/Sleep.kt` | `SleepTest` |
| Lecture de Santé Connect, question au réveil, repli sur l'heure fixe | `sleep/`, `reminder/CategoryReminders.kt` | `SleepWatchTest` avec une fausse source |
| Réglage « Sommeil au réveil » et page « Ce que Santé Connect donne » | `ui/sleep/` | `SleepScreenTest` |
| Note automatique distincte d'une note choisie, effacement définitif | `JournalDao.applyAutomatic`, `data/Migrations.kt`, `data/BackupFile.kt` | `DatabaseTest`, `MigrationTest`, `BackupTest` |
| Année en pixels, vues Semaines et Mois, choix d'un jour au doigt | `ui/year/` | `PixelLayoutTest`, `PixelYearAppTest` |
| Périodes de plusieurs jours, qui peuvent se superposer : note globale, catégories, texte | `domain/Period.kt`, `data/PeriodRecord.kt`, `data/PeriodDao.kt`, `data/DaySummaries.kt`, `ui/period/` | `PeriodTest`, `PeriodDataTest`, `PeriodScreenTest`, `MigrationTest` |
| Choisir les jours d'une période au doigt, à la création et ensuite, y compris sur deux années | `domain/DaySelection.kt`, `ui/year/PixelGrid.kt` | `DaySelectionTest`, `PeriodScreenTest` |
| Périodes sous le jour touché, étoile, « Voir les périodes » | `ui/year/YearScreen.kt`, `ui/period/PeriodListScreen.kt` | `PeriodScreenTest`, `PeriodDataTest`, `MigrationTest` |
| Pixels collés d'une période notée, dans l'année et le widget | `domain/PixelGlue.kt` | `PixelGlueTest`, captures relues à la main |
| Année par catégorie, avec ses propres statistiques | `data/YearData.kt`, `ui/year/YearScreen.kt` | `YearSourceTest`, `PixelYearAppTest` |
| Récap de l'année en pages : moyenne, mois, catégories, tags, mémorables, images | `domain/Recap.kt`, `data/YearRecap.kt`, `ui/recap/RecapScreen.kt` | `RecapTest`, `YearRecapTest`, `RecapScreenTest` |
| Récap raconté : phrases écrites par l'app, et textes de la personne cités mot pour mot | `data/RecapStory.kt`, `domain/French.kt`, `domain/Recap.kt` | `RecapStoryTest`, `RecapScreenTest` |
| Rapport d'une année par « mon app d'IA » : choix de ce qui part, texte montré en entier, partage, réponse collée ou partagée, relue avant d'être gardée, corrigée, effacée, exportée | `data/ReportRequest.kt`, `report/Reports.kt`, `data/ReportDao.kt`, `ui/report/ReportScreen.kt` | `ReportRequestTest`, `ReportScreenTest`, `MigrationTest`, `BackupTest` |
| Rapport écrit en partie par l'IA du téléphone (moyenne et tags), relu par l'app, phrases de l'app pour le reste et en cas de doute | `report/PhoneWriter.kt`, `report/PageFacts.kt`, `report/PagePrompt.kt`, `report/PageCheck.kt`, `ai/Writer.kt`, `ai/ModelFile.kt` | `PhoneWriterTest` avec une fausse IA, `PageCheckTest`, `PageFactsTest`, `ReportScreenTest`, mesures ci-dessous |
| Rapport écrit par un service en ligne : texte, destinataire, coût et conservation montrés avant l'envoi, coût réel après, erreurs au nom du service, « Essayer avec… » qui redemande l'accord | `online/`, `ui/report/ReportScreen.kt` | `OnlineFormatTest`, `OnlineWriterTest` avec un faux serveur local, `ReportScreenTest` |
| Connexions aux services en ligne (Claude, Gemini, OpenAI, Mistral, OpenRouter, Ollama, autre) : plusieurs à la fois, clé chiffrée liée à son serveur, réglages de la PR 33 repris | `online/Provider.kt`, `online/Connections.kt`, `online/KeyVault.kt` | `ProviderTest`, `ConnectionsTest` |
| « IA du récap » : laquelle écrit, état de l'IA du téléphone, ajout d'un service, « Tester », prix modifiable, modèles lus à l'ouverture du choix et gardés 6 h | `ui/ai/AisScreen.kt`, `ConnectionScreen.kt`, `ModelScreen.kt` | `AisScreenTest` |
| Une même interface, un même contrôle et les mêmes erreurs pour toutes les IA du rapport | `report/RecapAi.kt`, `report/AnswerCheck.kt` | `AnswerCheckTest`, `PhoneWriterTest`, `OnlineWriterTest` |
| Télécharger d'un toucher, dans l'app : taille, place et origine avant ; Wi-Fi seul au départ ; avancement, annulation, suivi après fermeture ; contrôle et rangement sans deux exemplaires | `download/`, `domain/DownloadRules.kt`, `domain/DownloadLists.kt`, `ui/components/DownloadPart.kt` | `DownloadsTest`, `MoverTest`, `MapScreenTest`, `NetworkRulesTest` |
| Deux portes vers Internet, rien en clair, aucune connexion de la carte | `online/Gateway.kt`, `download/Fetcher.kt`, `network_security_config.xml`, `ui/map/MapLibreSurface.kt` | `NetworkRulesTest`, `PrivacyTest` |
| Relire et corriger un jour, y compris un jour passé jamais noté | `ui/day/DayDetailScreen.kt` | `PixelYearAppTest` |
| Jours, moments et périodes mémorables, filtres par sorte et par raison, tri retenu, records de l'année | `data/MemorableDays.kt`, `ui/memorable/` | `MemorableDaysTest`, `PixelYearAppTest` |
| Moment mémorable sans sa journée, et l'inverse : dans son éditeur et dans la petite fenêtre du widget | `MomentEntity.memorable`, `ui/day/MomentScreen.kt`, `ui/quick/QuickEntry.kt` | `PixelYearAppTest`, `QuickEntryTest`, `MigrationTest`, `BackupTest` |
| Réglages : rappel, relance, catégories, seuils | `ui/settings/`, `data/Settings.kt` | `PixelYearAppTest`, `ReminderRulesTest`, `BackupTest` |
| Suppression définitive d'une catégorie, avec ce qu'elle efface | `CriterionDao.deleteForever`, `data/DeletionImpact.kt`, `ui/settings/SettingsDialogs.kt` | `DatabaseTest`, `CategoryRemindersTest`, `BackupTest`, `PixelYearAppTest` |
| Photos d'une journée : celles du jour, puis des 7 jours suivants, ou choix sans accès | `domain/PhotoRules.kt`, `photo/`, `ui/photo/` | `PhotoRulesTest`, `PhotoPickTest`, `PixelYearAppTest` |
| Photos d'une période, par jour puis les 7 jours suivants, copiées à l'enregistrement | `ui/photo/PhotoSource.kt`, `photo/PhotoStore.kt`, `ui/period/` | `PhotoPickTest`, `PhotoStoreTest`, `MigrationTest` |
| Photos et vidéos d'un moment, visibles aussi dans sa journée avec l'heure du moment ; les ranger dans un autre moment ou dans la journée seulement | `data/PhotoDao.kt`, `ui/photo/PhotoSource.kt`, `ui/photo/PhotoParts.kt`, `ui/day/MomentScreen.kt` | `MomentPhotosTest`, `PhotoStoreTest`, `DatabaseTest`, `MigrationTest`, `BackupTest` |
| Retirer plusieurs photos et vidéos d'un coup, depuis une grille | `ui/photo/PhotoGridScreen.kt`, `PhotoStore.remove` | `PhotoStoreTest`, `PhotoPickTest` |
| Informations de l'original gardées à l'ajout et montrées en glissant vers le haut | `domain/MediaInfo.kt`, `photo/MediaInfoReader.kt`, `data/MediaInfoDao.kt`, `ui/photo/MediaInfoSheet.kt` | `MediaInfoTest`, `PhotoStoreTest`, `PhotoPickTest`, `MigrationTest`, `BackupTest` |
| Retrouver dans la galerie l'original des photos ajoutées sans leurs informations | `domain/PhotoMatch.kt`, `photo/PhotoCompleter.kt`, `data/MediaSearchDao.kt`, `ui/photo/CompletePhotosScreen.kt` | `PhotoMatchTest`, `PhotoCompleterTest`, `MigrationTest`, `PixelYearAppTest`, mesures ci-dessous |
| Originaux introuvables : liste avec la raison, choix à la main dans la galerie, annulation | `ui/photo/PickOriginalScreen.kt`, `ui/photo/CompletePhotosScreen.kt`, `photo/PhotoCompleter.kt` | `PickOriginalTest`, `PhotoCompleterTest`, `MigrationTest` |
| Lieu des notes, mesuré une fois à l'enregistrement, retiré ou repris d'une photo | `place/Places.kt`, `place/Locator.kt`, `data/PlaceDao.kt`, `ui/place/PlaceParts.kt` | `PlacesTest`, `PlaceScreenTest`, `MigrationTest`, `BackupTest`, `PrivacyTest` |
| Nom de l'endroit : le sien, l'adresse sur accord, ou la ville la plus proche hors ligne | `domain/PlaceRules.kt`, `domain/CityIndex.kt`, `place/AddressFinder.kt` | `PlaceRulesTest`, `PlacesTest`, `PlaceScreenTest` |
| IA facultative : les cinq tags les plus probables en haut du choix | `domain/TagRanking.kt`, `ai/LocalAi.kt`, `ai/Embedder.kt`, `ui/ai/AiScreen.kt`, `ui/tag/TagParts.kt` | `TagRankingTest`, `LocalAiTest`, `AiScreenTest` |
| Adresse exacte hors ligne, d'après un fichier officiel par département | `domain/AddressIndex.kt`, `place/AddressFiles.kt`, `ui/place/AddressFilesScreen.kt` | `AddressIndexTest`, `AddressFilesTest`, `PlaceScreenTest` |
| Carte des endroits : ronds de la couleur de la moyenne, regroupés selon le zoom, panneau, filtre par année, liste qui dit la même chose | `domain/PlaceMap.kt`, `data/MapContent.kt`, `ui/map/MapScreen.kt`, `ui/map/PlacePanel.kt` | `PlaceMapTest`, `MapContentTest`, `MapScreenTest` |
| Fond de carte dans l'app, clair et sombre, sans aucune adresse Internet | `assets/map/`, `ui/map/MapStyle.kt`, `ui/map/MapLibreSurface.kt` | `MapStyleTest`, `PrivacyTest`, captures relues à la main |
| Cartes détaillées ajoutées par la personne : contrôle du fichier, place libre, progression, annulation, suppression | `place/Regions.kt`, `domain/RegionRules.kt`, `ui/map/MapBackgroundScreen.kt` | `RegionsTest`, `RegionRulesTest`, `MapScreenTest` |
| Choisir ou déplacer le lieu d'une journée ou d'un moment, même passés, sur la carte ou par le nom d'une ville | `ui/map/PickPlaceScreen.kt`, `Places.choose`, `CityIndex.search` | `MapScreenTest`, `PlacesTest`, `PlaceMapTest` |
| Cœur sur les photos favorites de la galerie | `photo/PhotoLibrary.kt`, `ui/photo/PhotoPickScreen.kt` | `PhotoLibraryTest`, `PhotoPickTest` |
| Vidéos sur une journée ou une période : durée, lecture dans l'app, copie avec progression et annulation | `photo/`, `ui/photo/VideoPlayer.kt` | `PhotoStoreTest`, `PhotoPickTest`, `MigrationTest` |
| Lieu gardé dans la copie : vidéo identique à l'original, photo réduite avec son lieu et sa date | `openOriginal` dans `photo/PhotoLibrary.kt`, `photo/PhotoFiles.kt` | `PhotoStoreTest`, `PhotoPickTest` |
| Maintenir et glisser pour choisir plusieurs photos et vidéos | `domain/RangeSelection.kt`, `ui/photo/DragSelect.kt` | `RangeSelectionTest`, `PhotoPickTest` |
| Tags d'une journée ou d'une période : poser, créer, renommer, supprimer, retrouver en liste et dans l'année | `data/Tags.kt`, `data/TagDao.kt`, `ui/tag/` | `TagDataTest`, `TagScreenTest`, `MigrationTest`, `BackupTest` |
| Tags proposés d'après le texte : mots-clés, accents, pluriels, négations, refus retenu | `domain/KeywordTags.kt`, `domain/Tags.kt` | `KeywordTagsTest`, `TagScreenTest` |
| Copies privées des photos : réduites, à l'endroit, sans fichier oublié | `photo/PhotoFiles.kt`, `photo/PhotoStore.kt`, `data/PhotoDao.kt` | `PhotoStoreTest`, `MigrationTest` |
| Export avec ou sans les photos, avec ou sans les vidéos (archive ZIP), et import | `data/BackupArchive.kt`, `ui/settings/` | `BackupTest`, `PhotoStoreTest`, `PixelYearAppTest` |
| Export et import JSON | `data/BackupFile.kt`, `data/BackupDao.kt` | `BackupTest`, `PixelYearAppTest` |
| Widgets : année, bilan, jours restants, dernier jour mémorable | `widget/`, `res/layout/widget_*.xml` | `WidgetDataTest`, `WidgetsTest`, captures relues à la main |
| Widget « Aujourd'hui » : lire la journée, étoile, petite fenêtre de saisie | `widget/WidgetViews.kt`, `ui/quick/` | `WidgetsTest`, `QuickEntryTest` |
| Petite fenêtre du widget : enregistrer pour la journée ou en moment | `ui/quick/QuickEntry.kt`, `DayViewModel.saveAs`, `OwnReason`, `Widgets.saveQuickMoment` | `QuickEntryTest`, `OwnReasonTest`, `PixelYearAppTest` |
| Widgets en 2 × 2, présentation selon la taille | `widget/TodayView.kt`, `widget/TextFit.kt`, `res/layout/widget_*_small.xml` | `TodayPresentationTest`, `WidgetsTest`, captures relues à la main |
| Note rapide depuis le widget, et « Annuler » | `JournalDao.quickRate`, `Widgets.quickRate`, `data/QuickNoteStore.kt` | `DatabaseTest`, `WidgetsTest`, `QuickNoteSyncTest`, `QuickEntryTest`, `PixelYearAppTest` |
| Petite fenêtre : glisser vers le haut ouvre l'app avec la saisie, vers le bas ferme | `ui/quick/SheetSwipe.kt`, `PixelYearApplication.handedDraft` | `SheetSwipeTest`, `QuickEntryTest`, `PixelYearAppTest` |
| Ouverture depuis un widget ou une notification, puis passage d'un onglet à l'autre | `ui/Destination.kt`, `ui/PixelYearApp.kt` | `PixelYearAppTest`, `TabsTest` |
| Thème clair et sombre, polices | `ui/theme/` | captures Robolectric relues à la main, pas de test |
| Permissions : notifications, redémarrage, lecture du sommeil et lecture en arrière-plan, lecture des images et des vidéos avec leur lieu, et position pendant l'usage. Internet pour le rapport en ligne et les fichiers demandés, jamais l'état du réseau ni la position en arrière-plan ; sauvegarde désactivée | `AndroidManifest.xml` | `PrivacyTest` |
| Release signée et publiée par GitHub quand un tag `v*` est créé | `.github/workflows/release.yml`, `.github/scripts/`, `app/build.gradle.kts` | scripts et APK essayés en local, voir « Non vérifié » |

Essayé aussi dans un émulateur Android 15 (Pixel 6), le 2026-12-30 : noter et enregistrer, accepter les notifications, recevoir le rappel du soir et ouvrir la journée depuis celui-ci, importer un fichier de 356 journées avec le sélecteur d'Android, afficher l'année, poser les widgets Année, Bilan et Dernier jour mémorable, passer minuit le 31 décembre.

Essayé dans le même émulateur le 2026-12-30, version des PR 5 à 8 installée par-dessus celle de la PR 4 : 357 journées et 2 moments conservés, moment à plusieurs catégories, année par catégorie, relance du matin, rappel d'une catégorie reçu et suivi, widget « Aujourd'hui » posé, étoile, note enregistrée depuis sa fenêtre.

Essayé dans un émulateur neuf (Android 15, Pixel 6) le 2026-12-30, version des PR 9 et 10 installée par-dessus celle de la PR 8 : 356 journées conservées et widget déjà posé intact, « Aujourd'hui » et « Bilan » posés en 2 × 2, « Aujourd'hui » redimensionné dans les deux sens, « Année » réduite en 2 × 2, cases, étoile et « Annuler », petite fenêtre tirée vers le haut avec une saisie puis vers le bas, bouton retour, suppression d'une catégorie.

Essayé dans l'émulateur Android 15 le 2026-12-31, version de la PR 11 installée par-dessus celle de la PR 10, avec une fausse montre écrite à part : explication, refus, accord partiel puis complet, vraie alarme de 5 h app fermée, nuit en retard, nuit corrigée, « Garder », page de vérification, accord retiré, « Tout arrêter ». Note du widget : base, widgets 2 × 2 et 4 × 2, fenêtre et app comparés après chaque geste, y compris app arrêtée.

Essayé dans l'émulateur Android 15 le 2026-12-31, version de la PR 12 installée par-dessus celle de la PR 11 : période de 24 jours créée avec le calendrier, pixels collés en vues Semaines et Mois, en clair et en sombre, au changement de bloc, de mois et d'année, dans le widget de l'année ; jour noté à part ; texte seul ; suppression. Puis, base version 5 mise à jour en version 6 sans perte : vrais gestes en vues Semaines et Mois, en clair et en sombre (appui long, glissement, reprise de chaque extrémité, croisement, Retour, défilement rapide inchangé), deux périodes superposées avec une catégorie.

Essayé dans l'émulateur Android 15 le 2026-12-31, base version 6 mise à jour en version 7 sans perte : période de janvier prolongée jusqu'en décembre de l'année d'avant, retour aux pixels depuis la saisie, étoile, périodes sous le jour touché, bout déplacé en vue Mois et en sombre, liste, tri des mémorables.

Essayé dans l'émulateur Android 15 le 2026-12-31, base mise à jour en version 8 sans perte, avec des images de test : accès refusé, partiel puis total, sélecteur d'Android sans accès, photo tournée avec position GPS remise à l'endroit et sans position, photo reçue plus tard, photo en grand, retrait, jour sans note, export en archive, archive abîmée refusée sans rien changer, import complet.

Essayé dans l'émulateur Android 15 le 2026-12-31, base version 8 mise à jour en version 9 sans perte, avec des images de test : photos d'une période proposées par jour, favoris, période abandonnée, enregistrée puis supprimée, carte, détail d'un jour, liste, nettoyage au lancement, export et import, 1 500 photos dans une période de 299 jours.

Essayé dans l'émulateur Android 15 le 2026-12-31 : APK release 1.0.0 installé par-dessus l'APK de debug 0.1.0. Base, photos et réglages identiques (sommes de contrôle), widgets toujours posés, accès conservés. App, note depuis le widget puis « Annuler », et rappel essayés ensuite.

Essayé dans l'émulateur Android 15 le 2026-12-31, installée par-dessus la v1 publiée sur GitHub, sans perte, avec des vidéos de test : accès aux vidéos demandé en plus de celui des photos, accès partiel, choix sans accès, glissement d'une section à l'autre, copie de 428 Mo annulée puis coupée par l'arrêt de l'app, lecture d'une vidéo tournée, export de 434 Mo et import. Une archive de 4,9 Go a été écrite et relue par Android avec 8 Mo de mémoire.

Essayé dans un émulateur Android 15 neuf le 2027-01-01, par-dessus la v1 publiée : accès aux photos déjà donné conservé, lieu accepté en plus d'un toucher, vidéo copiée identique à l'original octet pour octet, photo copiée avec ses coordonnées, puis les mêmes par le sélecteur d'Android, sans lieu.

Essayé dans l'émulateur Android 15 le 2027-01-01, base version 10 mise à jour en version 11 sans perte : tag créé depuis une journée, propositions avec et sans négation, tags dans l'année et en liste, confirmation de suppression, thème sombre et texte à 180 %.

Essayé dans l'émulateur Android 15 le 2027-01-01 depuis le vrai widget posé sur l'accueil : case touchée, fenêtre ouverte, « Moment » choisi puis enregistré, journée rendue à son état d'avant, widget à jour avec l'estimation, et saisie continuée dans l'app en glissant vers le haut.

Essayé dans l'émulateur Android 15 le 2027-01-01, base version 11 mise à jour en version 12 sans perte, journée réglée à 4 h et horloge avancée à la main : le widget posé reste sur la veille à 3 h 59 et change seul à 4 h 00, le rappel du soir arrive à son heure, et le 1er janvier à 1 h un moment va au 31 décembre, après ceux du soir.

Essayé dans l'émulateur Android 15 le 2027-01-01, base version 12 mise à jour en version 13 sans perte : photo avec les réglages d'un appareil et vidéo avec son lieu, panneau de l'essentiel, liste complète, et photo ajoutée par la v1 annoncée comme non conservée.

Récap essayé dans l'émulateur Android 15 le 2027-01-01, sur une année fictive de 323 jours comptés et 39 photos et vidéos : les six pages en clair, puis en sombre avec le texte à 180 %, une journée et une période ouvertes puis retour à la même page, au même endroit.

Rapport par l'IA du téléphone (Gemma 4 E2B), mesuré hors du dépôt le 2027-01-01 sur cinq années fictives jamais vues au réglage, 100 pages et 125 tirages. Consigne et contrôle gelés avant, lecture par une seule IA :

| Page | Repliées sur l'app | Montrables / acceptées | Fausses acceptées | Utilité, de 0 à 2 |
|---|---|---|---|---|
| Moyenne | 0/25 | 25/25 | 0 | 1,00 |
| Tags | 1/15 | 14/14 | 0 | 1,07 |
| Moments | 0/20 | 20/20 | 20, à cause d'une phrase de l'app, corrigée depuis | 1,00 |
| Mois | 5/20 | 11/15 | 0 | 0,73 |
| Catégories | 6/20 | 12/14 | 1 | 0,86 |

- Aucune page n'atteint l'utilité voulue de 1,5 : elle recopie surtout les phrases de l'app. Seules la moyenne et les tags lui sont donc confiées.
- Quatorze pages sans erreur n'excluent pas un vrai taux d'erreur de 20 %. D'où la relecture obligatoire et l'avertissement.
- Ministral 3 3B essayé aussi : 0 page acceptée sur 9, il inventait.
- Le contrôle en Kotlin répond comme celui de l'essai sur 4 009 textes, dont des milliers abîmés exprès.
- Vrai modèle essayé dans l'app, émulateur Android 15 avec 3 Go de mémoire : rapport écrit puis présenté à relire, en quelques minutes sur un PC chargé, 1,4 Go de mémoire au plus. C'était avec quatre pages confiées ; le passage à deux n'a été vérifié que par les tests. Il faut LiteRT-LM 0.20 au moins : la 0.18 refusait ce modèle.
- Pas mesuré : durée, chauffe et batterie sur un vrai téléphone.

Connexions aux IA en ligne, essayées dans l'émulateur Android 15 le 2027-01-01, réseau coupé, avec de fausses clés et des journées fictives : un service réglé avec l'APK d'avant (adresse, modèle et clé chiffrée par le vrai coffre d'Android) est repris par le nouveau, toujours prêt, et sa clé se relit. Claude et Mistral ajoutés, test et envoi sans réseau expliqués, « Essayer avec Claude » sans rien envoyer. Écrans relus en clair, en sombre, et en sombre à 180 %.

Recherche des originaux mesurée dans l'émulateur Android 15 le 2027-01-01, sur 32 images fabriquées, ajoutées une fois par la v1 publiée et une fois par l'APK de la PR 22, puis 42 leurres. Résultat identique les deux fois : 23 retrouvées et toutes justes, 7 laissées au choix de la personne, 2 introuvables, aucune erreur, 20 secondes.
- Retrouvées : 10 ordinaires, 8 dans une rafale (dont 4 où seul le grain change), 2 doublons, 1 plus petite que la copie, 1 reçue par messagerie, 1 capture d'écran parmi 4 presque identiques.
- Au choix : 4 dont l'original est supprimé mais pas sa voisine de rafale, 1 retouchée, 1 recompressée, 1 présente deux fois avec des informations différentes.
- Introuvables : 1 recadrée, ce qui est voulu, et 1 image transparente, qu'on devrait retrouver.
- Pas mesuré : vraies photos, HEIC, et un téléphone mis à jour vers un autre Android entre l'ajout et la recherche.

Photos introuvables, dans le même émulateur le 2027-01-01, toujours ajoutées par la v1 publiée :
- 17 images comme en font les téléphones (Ultra HDR, couleurs étendues, 50 mégapixels, panorama, tournées, JPEG progressif, dimensions impaires) : toutes retrouvées par l'APK de la PR 24. Ce n'était donc pas la cause.
- 9 images dont la vignette trompe ou dont l'original a changé : l'APK de la PR 24 n'en retrouvait qu'une. Ses résultats gardés et la nouvelle version installée par-dessus, 6 sont retrouvées et justes dès l'ouverture de l'écran. Les 3 autres (recadrée, passée en noir et blanc, supprimée) sont listées, avec leur raison.
- Choix à la main essayé : galerie ouverte sur le jour, comparaison, avertissement pour une image différente, passage à la suivante, annulation proposée.

Lieu des notes, essayé dans l'émulateur Android 15 le 2027-01-01 avec une position simulée : accord donné après une note, lieu de la journée en 3 secondes, lieu d'un moment aussitôt. Une case du widget touchée alors que l'app est fermée n'a pas de position, Android la refuse ; elle arrive en validant la note. 29 lieux d'anciennes photos rangés tout seuls.

APK d'essai de téléphone avec toutes les PR jusqu'à la carte (59 Mo), installé dans l'émulateur Android 15 le 2027-01-01 par-dessus la v1 publiée, puis, à part, par-dessus l'APK d'essai de la PR 24 : 360 journées, 360 notes de catégories, 2 périodes, 5 catégories et 9 photos identiques, fichiers compris. La base passe de 9 ou 14 à 16. Récap, carte, liste, réglages et recherche des originaux s'ouvrent, et une journée s'enregistre.

Carte, essayée dans l'émulateur Android 15 le 2027-01-01, avec 474 journées et 137 photos fictives, dont des lieux de part et d'autre du changement de date :
- ronds, panneau, journée ouverte puis retour au même endroit et au même panneau, filtre par année, liste, écran tourné, app mise de côté puis reprise, clair et sombre ;
- carte ouverte et fermée six fois : mémoire native et nombre de fils stables (21 à 24 Mo, 41 fils) ;
- vrai fichier de Mayotte (5,9 Mo) ajouté avec le sélecteur d'Android : côtes, rues et noms affichés ;
- jour de 2024 jamais noté, placé à Mamoudzou en cherchant « mamoudz » ;
- carte détaillée supprimée, puis carte rouverte ;
- une fois, sur un PC très chargé, l'écran tourné a bloqué l'app plus de 5 secondes (« ne répond pas ») : Android attendait que MapLibre finisse de dessiner une image. Huit rotations de suite ensuite, sans blocage.

Adresse, essayée le même jour dans le même émulateur, qui a les services de Google : sans permission Internet dans l'app, le service du téléphone répond bien. Rien ne part avant « Accepter » ; l'adresse s'affiche ensuite et reste en base. Pas vérifié : un téléphone sans ce service, et la justesse des adresses.

Adresses hors ligne, essayées le même jour dans le même émulateur avec le vrai fichier du Rhône (12,6 Mo) choisi dans les téléchargements : 353 879 adresses lues en 53 secondes sur un PC chargé, 6,9 Mo gardés, puis l'adresse d'un lieu affichée seule. Le fichier du Nord, le plus gros (36 Mo), passe aussi : 1 011 864 adresses en 119 secondes, 18 Mo gardés, sans manquer de mémoire. Pas vérifié : la durée et la mémoire sur un vrai téléphone.

Ville la plus proche, mesurée sur 7 500 adresses réelles tirées au hasard dans la Base Adresse Nationale (1 500 par département) : la bonne commune dans 87 % des cas dans le Rhône et à Paris, 89 % en Ille-et-Vilaine, 84 % en Lozère, 73 % en Haute-Corse. Sinon, une commune voisine : l'app écrit donc toujours « Près de ».

Le fichier couvre tous les pays : 211 747 villes hors de France et 34 969 communes françaises. Sur 50 endroits connus hors de France (Amériques, Europe, Afrique, Asie, Océanie), 44 donnent la bonne ville ; les 6 autres, un quartier ou la ville d'en face. 664 grandes villes ont leur nom français (Londres, Le Caire, Pékin) ; les autres gardent leur nom local.

IA des tags, mesurée sur PC le 2026-12-31 avec des exemples jamais vus pendant le réglage : le bon tag est dans les cinq premiers 43 fois sur 49 pour un texte et 53 fois sur 55 pour une photo. Choisi seul, un tag est faux une fois sur quatre pour un texte et une fois sur trois pour une photo, et « pas de dispute » propose dispute. Une photo ne propose jamais deuil, dispute ni maladie : le modèle le faisait pour 33 photos ordinaires sur 67, et les écarter ne fait perdre aucun bon tag du jeu de test, qui ne contenait pas de telle photo. `TagRankingTest` refait ces classements dans l'app et trouve les mêmes cinq premiers.

Essayé dans l'émulateur Android 15 le 2027-01-01 avec le vrai fichier de 388 Mo : choisi dans les téléchargements, copié et vérifié en 63 secondes, puis des idées pour un texte et deux photos. « 200 pages lues sous la couette » donne lecture en premier. Comptées sur un PC chargé : 10 à 20 secondes pour ouvrir le modèle et lire le texte, 20 secondes par photo. Pas vérifié : vitesse, chaleur et batterie sur un vrai téléphone.

Photos d'un moment, essayées dans l'émulateur Android 15 le 2027-01-01 avec des images et une vidéo fabriquées. Base version 17 mise à jour en version 18 : 3 journées, 3 moments, notes, tags et 3 photos et vidéos identiques, fichiers compris. Puis, en clair ou en sombre : photo et vidéo ajoutées depuis un moment enregistré, ajout depuis un moment nouveau et retour jusqu'à la journée, rangement d'une photo puis de plusieurs, filtre, photo retirée depuis le moment, moment supprimé. Journée, moment et filtre relus aussi avec le texte à 180 %.

Téléchargements, essayés dans l'émulateur Android 15 le 2027-01-01 avec les vrais sites : carte de Monaco (1,7 Mo) installée en 5 secondes ; carte d'Albanie (89 Mo) avec réseau coupé à 11 % puis app fermée, reprise seule par Android et installée à la réouverture ; IA des tags (388 Mo) en 75 secondes, empreinte exacte. Aucun reste dans le dossier de téléchargement. Pas vérifié : un vrai téléphone, l'attente du Wi-Fi sur un réseau mobile réel, et le fichier de 2,5 Go.

## Choix à connaître
- Un moment n'est mémorable que par son étoile, jamais par sa seule note : une note extrême ne rend mémorable que la journée. Dans la petite fenêtre du widget, l'étoile est celle de ce qu'on enregistre : tout de suite pour la journée, avec le reste pour un moment.
- Les phrases du récap ne disent que ce que les chiffres de la page disent déjà : ni cause, ni conseil, ni jugement. Une journée est « bonne » à partir de 7. Les mots de la personne sont cités tels quels, à part, entre guillemets : ceux de la meilleure journée et de la plus dure, et chaque moment marquant.
- L'IA des tags ne fait que proposer un ordre, seulement quand on ouvre le choix d'un tag. Elle n'ajoute rien et ne tourne jamais en arrière-plan. Six photos au plus par journée.
- Son fichier (388 Mo) se télécharge dans l'app, puis est vérifié par son empreinte : un autre modèle donnerait des vecteurs sans rapport. Ni lui ni ses calculs n'entrent dans l'export.
- Une catégorie non notée reste vide : la note globale ne la remplit pas et ne la modifie pas (demande de Timothe du 30 décembre). Avant la version 2 de la base, une catégorie sans note suivait la note globale ; ces jours-là, elle apparaît maintenant vide.
- Sans note globale, la journée est **estimée** : moyenne des catégories notées, où une note de la journée compte double de celle d'un moment. Sans aucune catégorie, moyenne des notes globales des moments. L'estimation n'est jamais enregistrée comme note globale.
- L'estimation compte dans l'année, les moyennes, les records, les jours mémorables et les widgets. La journée reste ouverte : le rappel est envoyé et la note globale demandée.
- On peut enregistrer des catégories ou une raison sans note globale.
- Si une note extrême est atteinte plusieurs fois dans l'année, toutes ses dates sont gardées.
- Une journée non close peut être mémorable si elle a été marquée à la main.
- Le transfert vers un nouveau téléphone est bloqué lui aussi, pas seulement le cloud : il faut exporter ses données avant d'en changer.

- Rien n'est écrit avant d'appuyer sur Enregistrer, sauf l'étoile et les moments. Un brouillon reste attaché à son jour, même si minuit passe.
- Une journée close garde une note globale : on peut la corriger, pas l'enlever.
- Dans le code, une catégorie s'appelle « criterion » : la base et l'export existaient avant ce mot.
- Le rappel n'a pas d'alarme exacte : il arrive entre 21 h 30 et 21 h 40, plus tard si le téléphone est en veille profonde. Un redémarrage ou un changement d'heure dans la soirée ne le perd pas : il sonne alors tout de suite. Arrivé après minuit, il est abandonné et la relance de 9 h prend le relais.
- La permission de notifier est proposée une seule fois, après une journée enregistrée. Refusée, l'app marche normalement.
- Au lecteur d'écran, le curseur avance par pas de 0,5.

- Le rappel d'une catégorie est désactivé par défaut et se règle dans « Rappels par catégorie ». Il part même si la note globale est donnée, mais pas si la catégorie est déjà notée ce jour-là, y compris dans un moment. Il n'a pas de relance.
- La journée finit à minuit par défaut. Réglée plus tard, jusqu'à 6 h, ce qui est noté avant compte pour la veille : jour en cours, année, jours restants, périodes, widgets et photos proposées. Seulement des heures entières : au passage à l'heure d'hiver, une demi-heure ferait revenir la veille.
- Changer ce réglage ne déplace rien de déjà noté. Une saisie en cours reste sur son jour. Un moment noté après minuit est enregistré comme tel et reste après ceux du soir.
- La nuit de sommeil reste toujours sur le jour du réveil, et le nom du fichier d'export garde la date du calendrier.
- Un rappel réglé entre 0 h et 5 h, ou avant la fin de la journée, parle de la journée qui finit ou vient de finir. Livré en retard, le rappel du soir vaut jusqu'à la fin de la journée.
- Un import remplace tout : journées, catégories et réglages. Il est vérifié en entier puis confirmé avant d'écrire, et la base ne change pas s'il échoue.
- Le nom d'une catégorie archivée reste pris : il faut la restaurer ou la supprimer.
- Supprimer une catégorie efface toutes ses notes. Un moment qui n'avait pas d'autre note disparaît avec son commentaire. Les notes globales, commentaires et étoiles des journées restent.
- Dans l'année, une catégorie vaut sa note de la journée, sinon la moyenne de ses moments, sinon le pixel reste vide. Les jours mémorables restent marqués par la journée entière, quelle que soit la catégorie montrée.
- On peut remonter jusqu'à l'année qui précède la première journée enregistrée.
- Sur la grille, glisser à l'horizontale parcourt les jours ; à la verticale, la page défile si elle dépasse de l'écran ; un appui long commence une sélection de plusieurs jours.
- Le récap prend les mêmes valeurs que l'écran Année : jours des périodes et estimations comprises. Une page sans assez de données n'existe pas.
- Récap : un mois est comparé à partir de 5 jours notés. Une catégorie apparaît à partir de 10 jours, et sa première moitié de jours notés est comparée à la seconde. Un tag ressort avec au moins 5 jours notés avec lui, 5 sans lui et un demi-point d'écart, et l'app dit que c'est une coïncidence.
- Récap : 12 photos et vidéos au plus, réparties sur l'année ; pas de page en dessous de 3. Toucher une image ouvre sa journée ou sa période.
- L'année est « en cours » jusqu'au 31 décembre compris, et jusqu'à la fin de cette journée si elle est réglée après minuit.

- Widgets en `RemoteViews`, sans Glance : Glance passe par WorkManager, qui ajoute trois permissions, dont l'état du réseau.
- Les widgets se mettent à jour après chaque enregistrement, à minuit et au changement d'heure ou de fuseau. L'alarme de minuit ne réveille pas le téléphone.
- Les textes des widgets utilisent la police du téléphone : l'écran d'accueil n'accepte pas les polices de l'app. Les nombres sont dessinés en image, en Jersey 10.
- Le widget « Aujourd'hui » ouvre une petite fenêtre par-dessus l'écran d'accueil : un widget Android n'accepte ni curseur ni champ de texte. L'étoile et les cases de note, elles, agissent directement.
- Les cases notent la journée affichée, en note entière : onze cases en large, cinq (1, 3, 5, 7, 9) en 2 × 2. Elles la closent comme un enregistrement normal, sans toucher au commentaire, à l'étoile ni aux catégories. La décimale se règle dans la petite fenêtre.
- « Annuler » remet la dernière note globale entrée normalement, même après plusieurs cases touchées, et ne change rien d'autre. Le widget le propose pour le jour affiché ; l'app aussi pour les jours passés, avec « Note du widget » et la note d'avant.
- La note du widget reste « à valider » tant qu'on ne l'a pas acceptée : bouton « Valider » dans l'app et la petite fenêtre, note globale choisie dans l'app, ou n'importe quelle modification enregistrée dans la fenêtre. Ouvrir la fenêtre ou l'app, l'étoile, ou enregistrer dans l'app une catégorie, un moment ou un commentaire ne la valident pas.
- Entre le widget et une note en cours dans l'app, le dernier geste l'emporte. La barre et « Annuler » retirent la note globale en cours, jamais le commentaire ni les catégories.
- L'export ne dit pas qu'une note vient du widget : elle y est une note normale. Un import efface cette information.
- Le widget « Aujourd'hui » montre deux catégories au plus, puis le nombre des autres ; aucune en 2 × 2.
- « Aujourd'hui » et « Bilan » ont une entrée 2 × 2 dans la liste des widgets. « Année » se réduit à la main : un mois par colonne, un jour par ligne, sans repères.
- La petite fenêtre enregistre pour la journée par défaut, ou en moment. Le moment reçoit seulement ce qui vient d'y être écrit : le texte et les notes que la journée avait déjà restent à elle. Changer d'avis ne perd rien.
- Une note des cases encore « à valider » passe au moment s'il est choisi, et la journée retrouve sa note d'avant, en une seule fois à l'enregistrement. L'étoile reste celle de la journée, et n'est donc pas montrée pour un moment.
- Dans cette fenêtre, toucher à côté, glisser vers le bas ou revenir en arrière ferme, sauf si une saisie n'est pas enregistrée. La croix abandonne la saisie.
- Glisser vers le haut continue dans l'app. La saisie suit, toujours pas enregistrée ; elle l'emporte champ par champ sur celle que l'app avait en cours pour ce jour.
- Le widget Année passe à trois bandes de quatre mois quand il est assez haut.

- Une période compte au moins 2 jours, sans maximum, jamais à venir. Elle est enregistrée à part : la supprimer rend les jours à leur état d'avant.
- Note globale d'un jour : la sienne, sinon la moyenne des notes globales des périodes qui le couvrent, sinon l'estimation. Une période ne clôt pas aujourd'hui : la note du soir reste demandée. Pour un jour passé, sa note globale suffit, et la relance du matin n'est pas envoyée.
- Catégorie d'un jour : la sienne (journée ou moments), sinon la moyenne des périodes qui la notent, sinon rien. Une note globale ne remplit jamais une catégorie. L'estimation compte une catégorie venue d'une période comme une catégorie de la journée.
- Moyenne simple, toutes les périodes à égalité. Ce qui vient d'une période est annoncé comme tel et n'est jamais proposé à l'enregistrement.
- Les périodes se superposent librement. Deux jours voisins sont collés s'ils prennent leur valeur d'une période commune ; chacun garde sa couleur. Une période avec seulement un texte ne change aucun pixel.
- Les jours d'une période se changent seulement sur les pixels. « Changer les jours » n'écrit rien avant « Enregistrer » et garde note, catégories, texte et étoile. Depuis la saisie, on revient aux pixels sans perdre ce qui est en cours.
- La sélection reste active quand on change d'année. Si un bout est ailleurs, un appui long y amène le plus proche, et une phrase l'explique. Un simple toucher n'abandonne alors pas la sélection.
- Au lecteur d'écran, des actions commencent la sélection, puis avancent ou reculent chaque bout d'un jour ou d'une semaine.
- Une période n'est mémorable que par son étoile, jamais par sa note. Elle apparaît une fois dans Mémorables, à la place de son dernier jour, et porte un seul repère dans les pixels, sur son premier jour montré.
- Mémorables va du plus récent au plus ancien par défaut. Pour les tris par note, ce qui n'a pas de note va à la fin, et à note égale le plus récent passe d'abord. Le tri choisi est retenu, mais pas exporté. Le widget reste du plus récent au plus ancien.
- Chaque jour couvert compte dans la moyenne. La plus haute et la plus basse journée sont cherchées parmi les jours notés un par un, sauf s'il n'y en a aucun. Une période ne rend pas ses jours mémorables ; l'étoile, si.
- Une photo appartient à une journée. Rien n'est ajouté sans la choisir. Sa date est celle de la prise de vue, sinon celle de son arrivée sur le téléphone : une photo reçue plus tard sans date apparaît donc dans les 7 jours suivants.
- L'accès aux images est demandé au premier ajout, en lecture seule. Refusé, le sélecteur d'Android reste disponible. Partiel, l'app ne propose que les photos accordées.
- L'app garde sa propre copie, de 2048 pixels au plus, avec son lieu et sa date de prise de vue. Ses autres informations sont à part, dans la base. L'original n'est jamais modifié ni supprimé, et le supprimer de la galerie ne change rien dans l'app.
- Une photo d'un moment reste une photo de sa journée : elle se voit dans les deux, et n'est copiée qu'une fois. Dans la journée, elle porte l'heure du moment et un carré de la couleur de sa note, estimée s'il n'a pas de note globale. « Tout voir » filtre alors par moment ; changer de filtre ne garde choisi que ce qui se voit. Supprimer le moment la laisse à la journée ; la supprimer depuis le moment la retire aussi de la journée, et l'app le dit avant.
- « Ranger » la met dans un autre moment de la même journée, ou dans la journée seulement. Une photo n'est que dans un moment à la fois, jamais dans celui d'un autre jour.
- Ajouter des photos à un moment nouveau l'enregistre d'abord : il lui faut donc déjà une note. Revenir en arrière ensuite ne l'annule pas.
- Sur la carte, une photo de moment reste à l'endroit où elle a été prise, comme avant : elle n'est pas montrée au lieu du moment.
- Un jour qui n'a que des photos est gardé, sans note. Il disparaît avec sa dernière photo.
- L'export avec photos ou vidéos est une archive ZIP, sinon un fichier JSON comme avant. Un import remplace tout, photos comprises : importer un export sans photos les efface, et l'app le dit avant de confirmer.
- Une vidéo est gardée entière, telle quelle : sa taille se dit avant, et la place libre compte toute la sélection. Une photo, elle, est réduite.
- Le lieu des photos et vidéos est gardé dans la copie de l'app depuis la version qui suit la v1 (demande de Timothe du 1er janvier 2027). Il est montré dans les informations de la photo, sert de lieu à sa journée sur la carte, et nulle part ailleurs. L'export avec photos ou vidéos le contient, et l'app le dit avant.
- Android cache le lieu tant que la personne ne l'accepte pas (`ACCESS_MEDIA_LOCATION`, demandé à l'ajout avec l'accès aux photos). Refusé, l'ajout marche pareil sans le lieu, et une ligne le dit.
- Le sélecteur d'Android cache toujours le lieu, photo comme vidéo, même avec cet accord : constaté le 2027-01-01 dans l'émulateur Android 15. L'app le dit à côté du bouton.
- Les photos ajoutées avec la v1 n'ont pas de lieu, et rien ne permet de le retrouver : il faut les retirer et les ajouter à nouveau.
- Annuler une copie ne garde rien de ce qu'elle ajoutait. Quitter l'écran ne l'arrête pas ; fermer l'app l'arrête, et le reste est effacé au lancement suivant.
- Un tag de journée est enregistré tout de suite, comme l'étoile, et ne clôt pas la journée. Ceux d'une période attendent son enregistrement. Un tag seul suffit à garder une journée ou une période.
- « Été » et « ete » sont le même tag. Renommer garde tout ; supprimer retire le tag partout, avec les périodes qui n'avaient que lui, annoncées avant.
- Les tags proposés viennent de mots-clés écrits dans l'app et du nom des tags existants. Rien ne s'ajoute sans un toucher. Il n'y a pas d'IA.
- Une négation dans la même phrase bloque la proposition, et dans le doute rien n'est proposé : « plus de sport » peut vouloir dire deux choses contraires.
- Lieu d'une note : une seule mesure après l'enregistrement, pour la journée en cours seulement, si la personne l'a accepté. L'accord n'est pas dans l'export. Retiré, un lieu ne revient pas tout seul.
- Une journée qui n'a qu'un lieu choisi à la main est gardée. Un lieu mesuré ou repris d'une photo ne suffit pas.
- Un endroit s'appelle par le nom donné par la personne (100 m autour, plus l'imprécision de la mesure, 100 m au plus), sinon par son adresse, sinon par la ville la plus proche. Changer un nom le change partout où il sert.
- Adresse exacte hors ligne : la personne choisit son département, l'app télécharge le fichier (Base Adresse Nationale, 1 à 36 Mo) et n'en garde que l'essentiel. L'adresse vient alors seule, pour tous les lieux à moins de 75 m d'une adresse connue, anciens compris, et passe avant le service du téléphone. Effacer le fichier garde les adresses déjà trouvées. Ces fichiers n'entrent pas dans l'export.
- Un numéro à partir de 5 000 est un repère de la base pour les lieux sans numéro : il n'est pas montré.
- Sinon, adresse exacte demandée au service du téléphone, qui peut l'envoyer à son fournisseur. Coupé au départ. Une fois accepté, les nouveaux lieux sont cherchés ; un ancien, seulement quand on touche « Chercher l'adresse ». Le résultat est gardé et n'est pas redemandé.
- La carte s'ouvre depuis l'écran Année, par son icône ou « Voir la carte ». Pas de quatrième onglet : la barre en a trois, et un texte agrandi y est déjà réduit pour tenir.
- Carte : une journée compte une fois par endroit. Elle y vaut la moyenne de ses moments d'ici, sinon sa valeur habituelle (note, périodes, estimation). Le nombre dans le rond est celui des jours, notés ou non ; la couleur ne vient que des jours notés, et reste neutre s'il n'y en a aucun.
- Une photo place sa journée là où elle a été prise, même si la journée a été notée ailleurs. Une photo de période compte pour le jour de sa prise de vue si on le connaît, sinon pour aucun jour.
- Les ronds se regroupent par cases posées sur le monde : déplacer la carte n'en change aucun, zoomer oui. Un rond large porte le nom du lieu où l'on est allé le plus, et dit jusqu'où il s'étend. Au-delà de 500 m, il ne porte que le nom de la ville, jamais une adresse ni un nom précis.
- La liste regroupe à environ 200 m, quel que soit le zoom de la carte.
- Le lieu d'une photo ne se change pas à la main : l'export ne garde que celui de l'original, et un import effacerait donc le changement. On peut déplacer la journée ou le moment.
- Retirer le lieu choisi à la main d'une journée qui n'avait que lui efface cette journée.
- Cartes détaillées : au format MBTiles et au schéma Shortbread, celui de Geofabrik. On cherche un pays ou une région, et l'app la télécharge. Rien n'est proposé de soi-même. Elles ne sont pas dans l'export. Son catalogue du 1er janvier 2027 en propose 356, dans le monde entier ; quelques pays n'en ont pas.
- La police de la carte dessine les alphabets latin, grec et cyrillique. Sur une carte détaillée, un nom dans un autre alphabet est écrit en anglais si le fichier le donne.
- L'APK n'a le code natif de la carte et de l'IA que pour les téléphones 64 bits. Un téléphone 32 bits garde tout le reste, la liste des lieux comprise, et l'app lui dit ce qui manque.
- Le fond inclus a la même précision partout dans le monde. Sans aucun lieu connu, le choix d'un lieu part du monde entier.
- La recherche de ville ne connaît qu'un nom par ville, en français pour les plus grandes : « Londres » trouve la capitale anglaise, « London » les villes du Canada et des États-Unis.
- Une proposition refusée, ou un tag retiré à la main, ne revient pas ce jour-là, sauf si un mot nouveau parle du même tag. Supprimer le tag oublie ses refus. Un refus ne crée pas de journée.
- Un jour d'une période porte aussi son tag dans l'année ; dans la liste, la période compte une seule fois.
- Maintenir une photo déjà ajoutée, ou « Tout voir », ouvre la grille pour en retirer plusieurs. Une seule confirmation, qui dit aussi si la journée ou la période disparaîtra avec elles. Dans une période pas encore enregistrée, rien n'est copié : pas de confirmation.
- À l'ajout, l'app garde tous les champs EXIF lisibles de l'original, son nom, sa taille et ses dimensions, et pour une vidéo ses formats, sa cadence et son débit. Les données propres au fabricant sont signalées par leur taille, pas gardées. 24 000 caractères au plus par photo.
- Une copie réduite n'est jamais présentée comme l'original : les deux résolutions ont chacune leur nom. Une valeur absente ou incompréhensible n'est pas montrée dans l'essentiel.
- Copies de la v1 : les pixels seulement. Copies des APK d'essai d'avant la version 13 de la base : date et lieu en plus. Toutes sont marquées « à compléter » dans la base, et aucune nouvelle ne l'est jamais. Une vidéo, copiée entière, dit elle-même presque tout.
- L'export avec photos ou vidéos contient aussi ces informations, et l'app le dit avant.
- Compléter les anciennes photos : l'app refait la réduction de chaque candidat et exige la même image, aux octets près hors informations. Le moindre écart va au choix de la personne. L'image gardée n'est remplacée que si la personne montre l'original elle-même et le demande ; l'ancienne reste alors jusqu'au choix suivant ou au prochain lancement, pour pouvoir annuler.
- Seules les photos d'avant la base version 13 sont cherchées, une seule fois, et sur demande. Proposé une fois dans Aujourd'hui, puis dans les réglages tant qu'il en reste. Une photo laissée « comme ça » n'est plus cherchée, mais son original peut toujours être choisi.
- On cherche autour de la date gardée dans la copie, puis autour de la journée ou de la période (45 jours avant, 90 après), puis dans toute la galerie.
- Une vignette de la galerie peut mentir : Android reprend celle de l'appareil photo, avec des bandes noires en 16:9 ou d'avant une retouche. L'app relit alors le fichier. Dans toute la galerie, elle ne le fait que si les proportions diffèrent, pour que la recherche reste courte.
- Les introuvables d'un APK d'essai plus ancien n'ont pas de raison : elles sont cherchées de nouveau à l'ouverture de l'écran, y compris celles où « Aucune » avait été répondu, que l'ancienne version ne distinguait pas.
- Choisir une photo qui semble différente reste permis, avec un avertissement : une photo recadrée ou retouchée ne peut pas être reconnue.
- Une ancienne vidéo se complète d'après sa propre copie. La galerie ne sert que si son lieu manque.
- Les photos d'une période lui appartiennent, pas à ses jours : changer ses jours les garde, la supprimer les efface de l'app. Le détail d'un jour les montre à part.
- Pour une nouvelle période, les photos choisies ne sont copiées qu'à l'enregistrement. Si l'une ne se lit plus, rien n'est enregistré et l'app le dit.
- Une période a besoin d'une note, d'un texte ou d'un tag pour être créée. Ensuite, des photos seules suffisent à la garder, par exemple après la suppression d'une catégorie. Elle disparaît quand il ne lui reste rien, et n'est pas dans un export sans photos.
- Le cœur vient du champ « favori » d'Android (`IS_FAVORITE`, Android 11 et après). L'app le lit seulement, et l'ordre des photos n'en dépend pas.
- « Sommeil au réveil » est désactivé au départ. Désactivé, Santé Connect n'est jamais appelé.
- La nuit est la période de sommeil la plus longue qui finit ce jour-là, d'au moins 3 heures et finie depuis 15 minutes. Une seule source : deux applications qui décrivent la même nuit ne s'ajoutent pas.
- La note proposée est celle de Pixel Year, pas celle de la montre : Santé Connect n'a pas de champ pour une note de sommeil. Elle suit la durée (9 de 7 h 30 à 9 h) et baisse d'au plus 3 points si on reste éveillé plus de 20 minutes.
- Elle est enregistrée sur la catégorie, marquée « d'après ta nuit », et compte dans l'estimation. Toute note de la personne la remplace pour la journée, un effacement aussi. Une note donnée dans un moment passe avant elle.
- La nuit est cherchée toutes les 15 à 25 minutes entre 5 h et midi, sans réveiller le téléphone. Une fois trouvée, il reste une seule relecture, en fin de plage, au cas où la montre l'aurait corrigée. Ouvrir l'app la relit aussi.
- La question n'est posée qu'une fois par jour, et pas si l'app est ouverte ou si le rappel à heure fixe est déjà parti. À l'heure fixe, une dernière lecture a lieu : le rappel ne part que si la nuit manque.
- Sans lecture en arrière-plan (refusée, ou Android 13 et avant), la nuit n'est lue qu'en ouvrant l'app, sans notification.
- Heures, phases et titre des nuits ne sont ni enregistrés ni exportés. Le réglage n'est pas exporté : l'accord ne vaut que pour un téléphone.

- Téléchargements : les deux IA ont une empreinte fixe, écrite dans l'app. Les cartes et les adresses changent chaque jour et leurs sites ne publient pas d'empreinte : l'app vérifie la connexion chiffrée, puis le contenu (carte lisible, département attendu, compression intacte). Un fichier bien formé mais faux chez la source ne se verrait pas.
- Le téléchargeur d'Android reprend seul après une coupure ou un redémarrage, et montre sa notification. L'installation se fait quand l'app est ouverte : sans service ni WorkManager, rien ne tourne autrement.

- IA du récap : tester ne choisit rien et ajouter une connexion non plus, la personne choisit. Effacer celle qui écrit laisse « Personne ». Le coût réel se voit tant que l'app reste ouverte, et n'est pas gardé avec le rapport.
- Les prix en ligne viennent, dans l'ordre, de la personne, de la liste du service (OpenRouter seulement), puis de la table du 1er janvier 2027. Sinon ils sont annoncés inconnus.
- L'IA du téléphone garde sa propre consigne, mesurée avec son contrôle : lui donner celle des autres demanderait de refaire la mesure.

## Manque
- Rien n'avertit dans l'app qu'une nouvelle version existe : Internet ne sert qu'au rapport écrit en ligne et aux fichiers demandés.
- IA par API : un modèle sur un ordinateur de la maison demande du HTTPS. Le HTTP en clair est interdit, et la permission d'accès au réseau local d'Android 17 n'est pas demandée : sans elle, l'appel finit en délai dépassé. Pas de réponse au fil de l'eau : on attend le texte entier.

## Non vérifié
- Aucun vrai service en ligne n'a été appelé : ni vraie clé, ni vraie réponse. Les demandes suivent la documentation lue le 1er janvier 2027.
- Gemini : sa documentation ne dit ni quel champ limite la longueur (`max_tokens` est envoyé), ni la forme de ses identifiants dans la liste (« models/ » est enlevé s'il y est).
- Mistral : les prix sont ceux des pages des modèles Large 4 et Small 4, que les noms en `-latest` sont supposés désigner.
- Le workflow de release : il ne peut tourner qu'avec un vrai tag. Les contrôles du tag et de l'APK ont été essayés en local, avec un mauvais tag, une mauvaise version et un commit hors de `main`.
- Un vrai téléphone.
- Fluidité : l'émulateur, sans carte graphique, était trop lent pour en juger.
- Android 8 (API 26) et Android 17 (API 37).
- Rappels en veille profonde, avec l'économie de batterie ou après un vrai redémarrage.
- Export avec le vrai sélecteur de fichiers, widget Jours restants posé.
- Lecteur d'écran. La carte a une liste équivalente et une recherche de ville, testées sans lui.
- Carte sur un vrai téléphone : fluidité, pincement à deux doigts, et temps d'affichage. L'émulateur, sans carte graphique, met plusieurs secondes. Un blocage en tournant l'écran y est aussi à surveiller.
- Carte avec une grande région (Rhône-Alpes : 495 Mo), ou plusieurs à la fois.
- Une vraie vidéo de téléphone : les vidéos de test viennent de ffmpeg. La lecture HDR n'a pas pu être essayée, l'émulateur ne sait pas décoder ce format.
- Favoris : la documentation d'Android ne demande aucun autre accès pour les lire, mais rien ne dit si la galerie OnePlus ou Google Photos remplissent ce champ. À essayer sur le téléphone.
- Photos au format HEIC ou d'un compte Google Photos, et Android 12 et avant pour l'accès aux images.
- Une vraie montre : on ne sait pas si OHealth écrit les phases, ni quand il envoie la nuit. La page « Ce que Santé Connect donne » sert à le vérifier.
- Santé Connect sur Android 13 et avant, où c'est une application à part.
- Contraste : à la note 0,6 le texte atteint 4,48 au lieu des 4,5 conseillés, le maximum avec les deux encres de la charte.

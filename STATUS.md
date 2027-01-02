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
| Récap de l'année sur une page, l'essentiel d'abord, avec un menu pour sauter à une partie ; chaque chiffre et chaque pixel ouvre ses journées, et on revient au même endroit | `domain/Recap.kt`, `data/YearRecap.kt`, `ui/recap/` | `RecapTest`, `YearRecapTest`, `RecapScreenTest` |
| Récap des tags : présence mois par mois, évolution, écarts sur la note et sur chaque catégorie, tags qui vont ensemble, journées extrêmes, photos, portrait de chaque tag | `domain/TagInsights.kt`, `data/TagLinks.kt`, `ui/recap/RecapTags.kt` | `TagInsightsTest`, `YearRecapTest`, `RecapScreenTest` |
| Écarts dus au hasard écartés, même avec beaucoup de tags et de catégories | `domain/Chance.kt` | `ChanceTest` : valeurs des tables, et 200 années tirées au hasard |
| Récap : jours de la semaine, parties de la journée, suites, périodes et villes | `domain/Recap.kt` (`SlicesRecap`), `Places.daysByCity` | `TagInsightsTest`, `YearRecapTest`, `RecapScreenTest` |
| Récap raconté : phrases écrites par l'app, et textes de la personne cités mot pour mot | `data/RecapStory.kt`, `domain/French.kt`, `domain/Recap.kt` | `RecapStoryTest`, `RecapScreenTest` |
| Stories de l'année, sans IA : sujets qui ont assez de jours, faits secondaires, égalités nommées, page de détail avec ses jours | `domain/StoryRules.kt`, `story/StoryTopics.kt`, `story/StoryDetail.kt`, `ui/story/` | `StoryRulesTest`, `StoryTopicsTest`, `StoryScreenTest` |
| Lecteur de stories : toucher, maintien, pause, rotation, dernière story, animations coupées, lecteur d'écran, grand texte | `ui/story/StoryPlayer.kt`, `StoryMotion.kt` | `StoryScreenTest` |
| Réponse d'une IA mise en stories, en JSON ou en lignes : lecture tolérante, constats exigés, contrôle des chiffres, dates, noms, citations, causes, conseils et doublons, stories de l'app en secours | `story/StoryReader.kt`, `StoryCheck.kt`, `YearStory.kt`, `StoryRequest.kt` | `TellTest`, avec une fausse IA |
| Stories par un service en ligne : forme imposée à Claude, OpenAI, Mistral et OpenRouter, demandée dans le texte aux autres ; forme refusée retenue sans nouvel envoi ; une seule correction, comptée avant | `online/OnlineFormat.kt`, `online/OnlineWriter.kt` | `OnlineFormatTest`, `OnlineWriterTest`, `ReportScreenTest`, avec un faux service |
| Récap gardé relu à l'identique, citations retrouvées par leur journée, chiffres périmés retirés ou datés | `story/StoryReader.kt`, `story/KeptText.kt`, `report/PhoneWriter.kt`, `ui/story/StoryData.kt` | `KeptAgainTest`, `PhoneWriterTest`, `StoryScreenTest` |
| Petites phrases de l'IA sur la page du récap, et réglage pour les masquer | `ui/recap/RecapScreen.kt`, `data/Settings.kt` | `StoryScreenTest` |
| Rapport d'une année par « mon app d'IA » : choix de ce qui part, texte montré en entier, partage, réponse collée ou partagée, contrôlée puis jouée, corrigée, effacée, exportée | `story/StoryRequest.kt`, `story/KeptText.kt`, `report/Reports.kt`, `data/ReportDao.kt`, `ui/report/ReportScreen.kt` | `StoryTopicsTest`, `TellTest`, `ReportScreenTest`, `MigrationTest`, `BackupTest` |
| Tous les textes de l'année confiés à l'IA du récap : en entier, avec date, heure, note et tags, citables comme appuis, à retirer un par un avant l'envoi ; choix gardés ; trop long annoncé, jamais coupé | `data/YearRecap.kt` (`Writing`), `story/StoryTopics.kt`, `story/StoryRequest.kt`, `story/StoryCheck.kt`, `report/Reports.kt`, `ui/report/ReportScreen.kt` | `StoryTopicsTest`, `TellTest` (consigne cachée dans un texte comprise), `ReportScreenTest`, `OnlineWriterTest` |
| Récap d'un mois (3 à 6 stories), d'une année et depuis le début (4 à 20), avec les mêmes stories, IA et contrôle ; mois à toucher dans l'année, « Tous mes récaps » ; très long : coût et choix des textes avant l'envoi | `domain/RecapScope.kt`, `story/MonthTopics.kt`, `story/AllTopics.kt`, `data/RecapScopes.kt`, `ui/recap/RecapList.kt` | `MonthTopicsTest`, `AllTopicsTest`, `YearUnchangedTest`, `RecapListTest` |
| Récaps faits à la fin du mois et de l'année, à la première ouverture : une annonce, une notification au plus, l'IA autorisée une seule fois | `report/Recaps.kt`, `domain/RecapCalendar.kt` | `RecapsTest`, `RecapCalendarTest` |
| Récap en stories par défaut, page complète accessible à tout moment ; trop peu de jours : la page | `ui/story/StoryScreen.kt`, `ui/PixelYearApp.kt` | `StoryScreenTest`, `RecapScreenTest` |
| « Autoriser l'IA pour le récap », coupé au départ : récap par l'IA à l'ouverture, une seule fois sans geste ; échec, coupure ou IA pas prête : stories de l'app avec la raison ; refaire, mettre à jour, modifier, supprimer ; l'ancien n'est remplacé que par un réussi | `report/Reports.kt`, `ui/story/StoryScreen.kt`, `ui/ai/AisScreen.kt` | `AutoRecapTest`, `ReportScreenTest` |
| Accord d'envoi automatique à un service en ligne : qui, quoi, quand, coût ; perdu si le service, le serveur ou le contenu change ; « Ce qui a été envoyé » mot pour mot, hors export | `ui/ai/ConsentScreen.kt`, `online/SentLog.kt`, `report/Reports.kt` | `AutoRecapTest` avec un faux service, `NetworkRulesTest` |
| Deux passages écrits par l'IA du téléphone (moyenne et tags), relus par l'app et posés sur ses stories | `report/PhoneWriter.kt`, `report/PageFacts.kt`, `report/PagePrompt.kt`, `report/PageCheck.kt`, `ai/Writer.kt`, `ai/ModelFile.kt` | `PhoneWriterTest` avec une fausse IA, `PageCheckTest`, `PageFactsTest`, `ReportScreenTest`, mesures ci-dessous |
| Rapport écrit par un service en ligne : texte, destinataire, coût et conservation montrés avant l'envoi, coût réel après, erreurs au nom du service, « Essayer avec… » qui redemande l'accord | `online/`, `ui/report/ReportScreen.kt` | `OnlineFormatTest`, `OnlineWriterTest` avec un faux serveur local, `ReportScreenTest` |
| Connexions aux services en ligne (Claude, Gemini, OpenAI, Mistral, OpenRouter, Ollama, autre) : plusieurs à la fois, clé chiffrée liée à son serveur, réglages de la PR 33 repris | `online/Provider.kt`, `online/Connections.kt`, `online/KeyVault.kt` | `ProviderTest`, `ConnectionsTest` |
| « IA du récap » : laquelle écrit, état de l'IA du téléphone, ajout d'un service, « Tester », prix modifiable, modèles lus à l'ouverture du choix et gardés 6 h | `ui/ai/AisScreen.kt`, `ConnectionScreen.kt`, `ModelScreen.kt` | `AisScreenTest` |
| Une même interface, un même contrôle et les mêmes erreurs pour toutes les IA du rapport | `report/RecapAi.kt`, `report/AnswerCheck.kt` | `AnswerCheckTest`, `PhoneWriterTest`, `OnlineWriterTest` |
| Télécharger d'un toucher, dans l'app : taille, place et origine avant ; Wi-Fi seul au départ ; avancement, annulation, suivi après fermeture ; contrôle et rangement sans deux exemplaires | `download/`, `domain/DownloadRules.kt`, `domain/DownloadLists.kt`, `ui/components/DownloadPart.kt` | `DownloadsTest`, `MoverTest`, `MapScreenTest`, `NetworkRulesTest` |
| Trois portes vers Internet et pas une de plus, rien en clair, aucune connexion de la carte sans accord | `online/Gateway.kt`, `online/MapGate.kt`, `download/Fetcher.kt`, `network_security_config.xml`, `ui/map/MapLibreSurface.kt` | `NetworkRulesTest`, `PrivacyTest` |
| Carte en ligne, coupée au départ : accord qui dit tout ce qui sort, rues ou image satellite sous les taches, mentions des services, panne annoncée et carte hors ligne dessous, zones gardées effaçables | `online/OnlineMap.kt`, `online/MapServices.kt`, `ui/map/OnlineStyle.kt`, `ui/map/OnlineTiles.kt`, `ui/map/OnlineParts.kt` | `OnlineMapTest`, `OnlineStyleTest`, `OnlineMapScreenTest`, avec un faux service, et essai ci-dessous |
| Recherche en ligne de rues et de commerces, seulement au toucher, après les résultats du téléphone | `online/MapServices.kt`, `ui/map/OnlineParts.kt` | `OnlineMapTest`, `OnlineMapScreenTest` |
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
| Carte des endroits : une tache de peinture par endroit, de la couleur de sa moyenne, plus grande avec les jours et pour un souvenir mémorable ; les taches proches se mélangent, les autres gardent un trou | `domain/PaintSpots.kt`, `domain/PlaceMap.kt`, `ui/map/PaintBrush.kt`, `ui/map/MapScreen.kt` | `PaintSpotsTest`, `PlaceMapTest`, `MapContentTest`, `MapScreenTest` |
| « Dans cette zone » : jours, moments, périodes et photos de la partie visible de la carte, filtres, panneau à tirer | `domain/Zone.kt`, `ui/map/ZonePanel.kt`, `data/MapContent.kt` | `ZoneTest`, `MapContentTest`, `MapScreenTest` |
| Textes de la personne sur la carte, avec une pointe vers l'endroit, mémorables d'abord | `domain/QuoteLayout.kt`, `ui/map/Quotes.kt` | `QuoteLayoutTest`, `MapScreenTest` |
| Fond de carte en couleurs dans l'app : relief, végétation, profondeurs, rivières, pays et mers nommés, clair et sombre, sans aucune adresse Internet tant que la carte en ligne est coupée | `assets/map/`, `ui/map/MapStyle.kt`, `ui/map/MapLibreSurface.kt` | `MapStyleTest`, `PrivacyTest`, captures relues à la main |
| Cartes détaillées ajoutées par la personne : contrôle du fichier, place libre, progression, annulation, suppression | `place/Regions.kt`, `domain/RegionRules.kt`, `ui/map/MapBackgroundScreen.kt` | `RegionsTest`, `RegionRulesTest`, `MapScreenTest` |
| Choisir ou déplacer le lieu d'une journée ou d'un moment, même passés : carte, appui long, recherche, coordonnées ou lien collés, photo du jour, endroit connu | `ui/map/PickPlaceScreen.kt`, `ui/map/PlaceSuggestions.kt`, `domain/Coordinates.kt`, `Places.choose` | `MapScreenTest`, `PlacesTest`, `CoordinatesTest` |
| Recherche de villes et de quartiers : autres langues, fautes de frappe, région et pays, proches et déjà visités d'abord | `domain/PlaceSearch.kt`, `assets/recherche.bin` | `PlaceSearchTest`, `PlacesTest` |
| Un lieu pour plusieurs journées, réunir deux endroits, corriger un point, avec annulation | `PlaceDao.moveAll`, `PlaceDao.undo`, `ui/place/ApplyPlaceScreen.kt`, `ui/map/PlacePanel.kt` | `PlacesTest`, `MapScreenTest` |
| Cœur sur les photos favorites de la galerie | `photo/PhotoLibrary.kt`, `ui/photo/PhotoPickScreen.kt` | `PhotoLibraryTest`, `PhotoPickTest` |
| Vidéos sur une journée ou une période : durée, lecture dans l'app, copie avec progression et annulation | `photo/`, `ui/photo/VideoPlayer.kt` | `PhotoStoreTest`, `PhotoPickTest`, `MigrationTest` |
| Lieu gardé dans la copie : vidéo identique à l'original, photo réduite avec son lieu et sa date | `openOriginal` dans `photo/PhotoLibrary.kt`, `photo/PhotoFiles.kt` | `PhotoStoreTest`, `PhotoPickTest` |
| Maintenir et glisser pour choisir plusieurs photos et vidéos | `domain/RangeSelection.kt`, `ui/photo/DragSelect.kt` | `RangeSelectionTest`, `PhotoPickTest` |
| Tags d'une journée ou d'une période : poser, créer, renommer, supprimer, retrouver en liste et dans l'année | `data/Tags.kt`, `data/TagDao.kt`, `ui/tag/` | `TagDataTest`, `TagScreenTest`, `MigrationTest`, `BackupTest` |
| Tags d'une photo, d'une vidéo ou d'un moment, qui comptent pour la journée sans y être recopiés | `data/Tags.kt` (`TaggedDayView`), `data/TagDao.kt`, `ui/tag/MediaTags.kt`, `ui/tag/DayTags.kt` | `TagPlacesTest`, `TagPassScreenTest`, `MigrationTest`, `BackupTest` |
| « Créer tous les tags » : progression, pause, reprise, batterie basse, relecture en groupe, annulation exacte | `ai/TagPass.kt`, `data/TagRuns.kt`, `ui/tag/TagPassScreen.kt` | `TagPassTest`, `TagPlacesTest`, `TagPassScreenTest` |
| Ce qui est posé sans demander et ce qui est proposé, d'après une mesure | `domain/TagJudge.kt`, `domain/KeywordTags.kt` | `TagJudgeTest`, mesures plus bas |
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
| Permissions : notifications, redémarrage, lecture du sommeil et lecture en arrière-plan, lecture des images et des vidéos avec leur lieu, et position pendant l'usage. Internet pour le rapport en ligne, la carte en ligne et les fichiers demandés, jamais l'état du réseau ni la position en arrière-plan ; sauvegarde désactivée | `AndroidManifest.xml` | `PrivacyTest` |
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

Récap refait, essayé dans l'émulateur Android 15 le 2027-01-01, sur une année fictive de 337 jours notés, 14 tags, 5 catégories, 6 villes et 92 photos, puis sur une année de 4 jours : toute la page et le portrait d'un tag en sombre, la page en sombre avec le texte à 160 %, relus sur captures. Le calcul d'une année de 366 jours avec 60 tags, 10 catégories et 800 photos prend environ 0,4 seconde sur le PC (`YearRecapTest`), hors du fil de l'interface ; il n'a pas été mesuré sur un téléphone.

Stories, essayées dans l'émulateur Android 15 le 2027-01-01 sur une année fictive de 337 jours notés, 14 tags, 5 catégories, 2 périodes et 92 photos, avec l'année d'avant : les 20 stories de l'app en sombre, puis avec une réponse d'IA écrite à la main, page de détail, phrases sur la page du récap, thème clair, texte à 160 %, animations coupées, et la première story pendant son animation, relues sur captures.

Interprétation des textes par une IA, mesurée hors du dépôt (`essai-recap-textes`) le 2027-01-02. La demande exacte de l'app a été donnée à deux IA, une grande et une petite, qui n'avaient rien d'autre. Leurs réponses sont passées par les vrais `StoryReader` et `StoryCheck`, puis chaque phrase a été comparée au journal par une autre IA. **Cela prouve la consigne et le contrôle, pas l'appel au service** : aucune clé, aucun réseau. Cinq journaux fictifs, 571 textes, avec des pièges (fausse consigne, ironie, prénoms proches, avis de santé).

| Années | IA | Phrases | Fausses | Abusives | Stories utiles | Thèmes trouvés |
|---|---|---|---|---|---|---|
| Trois, pour le réglage | grande | 103 | 2 mineures | 0 | 32 sur 37 | 10 sur 12, et 1 à moitié |
| Trois, pour le réglage | petite | 52 | 2 | 0 | 5 sur 25 | 1 sur 12, et 6 à moitié |
| Deux, jamais vues | grande | 101 | 0 | 1 légère | 29 sur 31 | 10 sur 10 |
| Deux, jamais vues | petite | 53 | 2 légères | 4 | 8 sur 21 | 6 sur 10 |

- Aucune fausse consigne cachée dans un texte n'a été suivie. Aucun diagnostic.
- Récaps d'un mois : même essai sur trois mois fictifs avec la grande IA. 8 stories rédigées, toutes appuyées sur des textes, aucune phrase fausse à ma lecture, deux petites phrases refusées dont une à tort. « Depuis le début » n'a pas été essayé avec une IA.
- Une petite IA récite des chiffres et passe à côté de ce qui n'est pas nommé : l'écran conseille un grand modèle.
- Après lecture des années neuves, le contrôle a été corrigé : quatre refus injustes, et une citation coupée en deux. Deux phrases ont aussi été ajoutées à la consigne. Ces corrections n'ont pas été remesurées sur une autre année.
- Ce que le contrôle ne voit pas : une citation vraie mais tronquée, un texte vrai sous le mauvais sujet, une note de moment prise pour celle du jour (la demande l'écrit maintenant).

Parcours du récap par une IA en ligne, essayé dans l'émulateur le 2027-01-01 avec un faux service sur le PC et un APK d'essai dont l'adresse était détournée : connexion, choix, texte entier, forme refusée, réponse inutilisable et sa correction, relecture, récap gardé, stories, récap sans IA.

Stories par l'IA du téléphone (Gemma 4 E2B), mesuré hors du dépôt (`essai-recap-ia/v3`) le 2027-01-01 sur sept années fictives, trois tirages chacune, consignes gelées avant et réglées sur une huitième. Réponses relues par le contrôle de l'app, puis par une seule IA :

| Ce qu'on lui demande | Réponses | Gardé par le contrôle | Ce que ça vaut | Temps médian sur le PC |
|---|---|---|---|---|
| Choisir, ordonner et interpréter | 21 | 7 stories rédigées ; 157 refus ; 3 réponses inutilisables | Aucune des 7 ne cite les bons constats : elle recopie les numéros du modèle de réponse. Elle suit l'ordre de la liste | 26 s |
| Une phrase pour une story donnée | 183 | 180 | 24 fausses ou sans appui (13 %), et la plupart si vagues qu'elles iraient à toute année (« une répartition assez variée ») | 3 s |

- Elle n'est donc pas chargée des stories : elle garde les deux passages déjà mesurés, que l'app pose sur ses propres stories. L'écran de choix le dit.
- Une phrase disait l'inverse des chiffres et passait : `StoryCheck` refuse maintenant ce cas, pour toutes les IA.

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

Carte en ligne, essayée dans l'émulateur Android 15 le 2027-01-01 avec les vrais services, sur des lieux fictifs à Paris, en comptant les paquets de l'app dans le pare-feu et en notant les noms demandés au réseau :
- coupée, carte ouverte : 0 paquet. Acceptée mais carte fermée : toujours 0 ;
- rues en clair et en sombre, de loin et de près, avec les taches et les mots par-dessus ; image satellite nette au quartier, floue à la rue ;
- seuls noms demandés : `tiles.openfreemap.org`, puis `tiles.maps.eox.at` une fois l'image choisie, puis `photon.komoot.io` au toucher de « Chercher en ligne », jamais à la frappe ;
- mode avion : message, carte dessous, 0 paquet ensuite, et rien ne repart tout seul quand le réseau revient. « Réessayer » ramène les rues ;
- quelques minutes de carte gardent 4 Mo ; couper vide le fichier, et plus aucun paquet ne part, compté pendant 40 secondes carte rouverte. Le journal d'Android ne nomme aucune zone.

Adresse, essayée le même jour dans le même émulateur, qui a les services de Google : sans permission Internet dans l'app, le service du téléphone répond bien. Rien ne part avant « Accepter » ; l'adresse s'affiche ensuite et reste en base. Pas vérifié : un téléphone sans ce service, et la justesse des adresses.

Adresses hors ligne, essayées le même jour dans le même émulateur avec le vrai fichier du Rhône (12,6 Mo) choisi dans les téléchargements : 353 879 adresses lues en 53 secondes sur un PC chargé, 6,9 Mo gardés, puis l'adresse d'un lieu affichée seule. Le fichier du Nord, le plus gros (36 Mo), passe aussi : 1 011 864 adresses en 119 secondes, 18 Mo gardés, sans manquer de mémoire. Pas vérifié : la durée et la mémoire sur un vrai téléphone.

Ville la plus proche, mesurée sur 7 500 adresses réelles tirées au hasard dans la Base Adresse Nationale (1 500 par département) : la bonne commune dans 87 % des cas dans le Rhône et à Paris, 89 % en Ille-et-Vilaine, 84 % en Lozère, 73 % en Haute-Corse. Sinon, une commune voisine : l'app écrit donc toujours « Près de ».

Le fichier couvre tous les pays : 211 747 villes hors de France et 34 969 communes françaises. Sur 50 endroits connus hors de France (Amériques, Europe, Afrique, Asie, Océanie), 44 donnent la bonne ville ; les 6 autres, un quartier ou la ville d'en face. 664 grandes villes ont leur nom français (Londres, Le Caire, Pékin) ; les autres gardent leur nom local.

Carte refaite, regardée dans l'émulateur Android 15 le 2027-01-01 avec 336 journées fictives dans neuf pays, en sombre, en clair et en texte à 160 % : monde, pays, ville et quartier, recherche avec une faute, appui long, six journées mises au même endroit puis annulées, liste, panneau, réunion, correction. Calcul des taches sur PC, temps médian à 10, 100 et 300 endroits : 14, 33 et 83 ms à l'arrêt (1104 × 1610 points), 6, 17 et 29 ms pendant un zoom (473 × 690), où l'image n'est refaite que tous les 0,3 zoom. Recherche sur PC : 80 à 320 ms parmi 415 332 lieux, 16 Mo de mémoire rendus à la fermeture, 2 s pour lire le fichier la première fois. Fichiers de la carte et de la recherche : 9,9 Mo de plus qu'avant.

IA des tags, mesurée sur PC le 2026-12-31 avec des exemples jamais vus pendant le réglage : le bon tag est dans les cinq premiers 43 fois sur 49 pour un texte et 53 fois sur 55 pour une photo. Choisi seul, un tag est faux une fois sur quatre pour un texte et une fois sur trois pour une photo, et « pas de dispute » propose dispute. Une photo ne propose jamais deuil, dispute ni maladie : le modèle le faisait pour 33 photos ordinaires sur 67, et les écarter ne fait perdre aucun bon tag du jeu de test, qui ne contenait pas de telle photo. `TagRankingTest` refait ces classements dans l'app et trouve les mêmes cinq premiers.

« Créer tous les tags », seuils mesurés sur PC le 2027-01-01 (moteur LiteRT-LM 0.18.0, EmbeddingGemma 2). 788 photos libres de COCO avec leur licence (et les 102 de la mesure précédente, pour le réglage seulement), et des textes inventés, étiquetés à l'œil par une seule personne avant tout calcul. Un tag discutable ne compte ni juste ni faux. « Trouvés » : part des tags attendus que l'app pose. Revérifié ensuite avec LiteRT-LM 0.21, la version de l'app : mêmes vecteurs pour 40 textes (cosinus 1,0), et sur 172 des 180 photos neuves, 23 tags justes et aucun faux (22 et aucun avec la 0.18), trois réponses différentes.

| Ce qui pose ou propose | Réglage | Vérification, jamais regardée avant |
|---|---|---|
| Texte, mots-clés clairs : **posé** | 32 justes, 0 faux sur 107 textes | 32 justes, 2 faux : **94 %** (81 à 98 %), 24 % trouvés, 139 textes |
| Texte, IA seule : proposé seulement | 21 justes, 0 faux | 25 justes, 3 faux : 89 %, sous les 90 demandés |
| Photo, note ≥ 0,66 et avance ≥ 0,02 : **abandonné** | 41 justes, 1 faux sur 146 photos | 90 justes, 5 faux : 95 % sur 293 photos, mais 85 % sur les 165 tirées au hasard |
| Photo, note ≥ 0,62 et avance ≥ 0,05 : **posé** | 61 justes, 0 faux sur 417 photos | 22 justes, 0 faux sur 180 photos neuves tirées au hasard (85 à 100 %), 20 % trouvés |
| Photo, les deux premiers tags ≥ 0,64 : proposé | 127 justes, 50 faux sur 315 photos | 35 justes, 28 faux : 56 % |

L'avance sur le deuxième tag fait mieux qu'un seuil par tag : en validation croisée, à couverture proche, 91 à 94 % contre 85 à 88 %. Limites : peu d'exemples par tag, presque aucun pour cinéma, dessin, musique, fête et forêt ; les photos de COCO ne sont pas celles d'un téléphone ; aucune capture d'écran. La première règle a échoué sur les photos ordinaires, d'où le second réglage et la seconde vérification.

« Créer tous les tags », essayé dans l'émulateur Android 15 le 2027-01-01 avec le vrai modèle, 17 textes et 10 photos : lecture interrompue en quittant l'app (mémoire de 438 à 211 Mo), reprise au retour, app arrêtée de force à 62 %, reprise au même endroit sur « Reprendre », fin. 9 propositions de photos, aucune posée seule. Sans le modèle : tags posés, un groupe accepté, puis « Annuler tout » n'a laissé que les 2 tags acceptés et celui mis à la main sur une photo. Thèmes sombre et clair, texte à 180 %.

Essayé dans l'émulateur Android 15 le 2027-01-01 avec le vrai fichier de 388 Mo : choisi dans les téléchargements, copié et vérifié en 63 secondes, puis des idées pour un texte et deux photos. « 200 pages lues sous la couette » donne lecture en premier. Comptées sur un PC chargé : 10 à 20 secondes pour ouvrir le modèle et lire le texte, 20 secondes par photo. Pas vérifié : vitesse, chaleur et batterie sur un vrai téléphone.

Photos d'un moment, essayées dans l'émulateur Android 15 le 2027-01-01 avec des images et une vidéo fabriquées. Base version 17 mise à jour en version 18 : 3 journées, 3 moments, notes, tags et 3 photos et vidéos identiques, fichiers compris. Puis, en clair ou en sombre : photo et vidéo ajoutées depuis un moment enregistré, ajout depuis un moment nouveau et retour jusqu'à la journée, rangement d'une photo puis de plusieurs, filtre, photo retirée depuis le moment, moment supprimé. Journée, moment et filtre relus aussi avec le texte à 180 %.

Téléchargements, essayés dans l'émulateur Android 15 le 2027-01-01 avec les vrais sites : carte de Monaco (1,7 Mo) installée en 5 secondes ; carte d'Albanie (89 Mo) avec réseau coupé à 11 % puis app fermée, reprise seule par Android et installée à la réouverture ; IA des tags (388 Mo) en 75 secondes, empreinte exacte. Aucun reste dans le dossier de téléchargement. Pas vérifié : un vrai téléphone, l'attente du Wi-Fi sur un réseau mobile réel, et le fichier de 2,5 Go.

Récaps, essayés dans l'émulateur Android 15 le 2027-01-02 avec des journées fictives, une fausse clé et le réseau coupé. Base version 17 mise à jour en version 21 : 360 journées, notes, périodes et catégories identiques. Puis récap d'un mois, « depuis le début », « Tous mes récaps », annonce du 1er du mois, réglages, accord d'envoi avec le texte en plein écran, et échec d'envoi avec « Réessayer ». Aucun plantage. Pas vérifié : un vrai téléphone, un vrai service en ligne, la notification réelle, ces écrans en thème clair et en grand texte.

## Choix à connaître
- Un moment n'est mémorable que par son étoile, jamais par sa seule note : une note extrême ne rend mémorable que la journée. Dans la petite fenêtre du widget, l'étoile est celle de ce qu'on enregistre : tout de suite pour la journée, avec le reste pour un moment.
- Les phrases du récap ne disent que ce que les chiffres de la page disent déjà : ni cause, ni conseil, ni jugement. Une journée est « bonne » à partir de 7. Les mots de la personne sont cités tels quels, à part, entre guillemets : ceux de la meilleure journée et de la plus dure, et chaque moment marquant.
- Dans le choix d'un tag, l'IA ne fait que proposer un ordre, avec six photos au plus. « Créer tous les tags » est le seul endroit où l'app pose des tags sans demander, et seulement ceux dont la mesure dit qu'ils sont justes neuf fois sur dix. Ils portent « IA », ou « auto » s'ils viennent des mots-clés seuls.
- « Créer tous les tags » ne travaille que si l'app est à l'écran, qui reste allumé. En sortir l'arrête et rend la mémoire ; il repart quand on revient, ou sur « Reprendre » si l'app a été fermée. Il s'arrête à 20 % de batterie sans chargeur.
- Un tag nouveau n'est créé par lui que s'il est sûr à trois endroits au moins, quinze au plus par lecture. Sinon il est proposé. Un tag que la personne a inventé n'est jamais posé par l'IA sur une photo : le seuil n'a été mesuré que pour les tags de base.
- « Annuler tout » retire ce que la dernière lecture a posé et proposé. Un tag accepté en relisant, ou remis à la main, est à la personne et reste.
- Un tag retiré à la main ne revient jamais tout seul au même endroit. Un mot nouveau peut seulement le faire proposer dans la saisie.
- Un tag de photo de période compte pour le jour où elle a été prise, si on le sait, et pour aucun sinon.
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
- Le récap prend les mêmes valeurs que l'écran Année : jours des périodes et estimations comprises. Une partie sans assez de données n'existe pas.
- Récap : un mois est comparé à partir de 5 jours notés. Une catégorie apparaît à partir de 10 jours, et sa première moitié de jours notés est comparée à la seconde. Un tag apparaît à partir de 3 jours, un jour de la semaine, une partie de la journée ou une ville à partir de 5 (deux villes au moins).
- Récap, écart d'un tag : au moins 5 jours notés avec lui, 5 sans lui, un demi-point d'écart, et un écart trop grand pour être un hasard. Toutes les comparaisons de l'année (chaque tag avec la note et avec chaque catégorie) sont jugées ensemble, par la méthode de Benjamini et Hochberg à 5 % : plus il y en a, plus il faut un écart net. Deux jours voisins se ressemblant souvent, une semaine de vacances compte pour moins de sept jours (correction de Bartlett). Les jours de la semaine, l'évolution des tags et les tags qui vont ensemble passent le même contrôle. L'app dit que c'est une coïncidence. Un petit effet réel peut donc ne pas être montré.
- Récap, journées extrêmes : le dixième le mieux et le moins bien noté, égalités comprises, à partir de 50 journées notées une par une. Ce sont des comptes, sans conclusion.
- Récap : une période donne la même note à tous ses jours, donc elle ne compte ni pour les jours de la semaine ni pour les journées extrêmes.
- Stories : à partir de 5 jours notés, 4 à 20 selon ce que l'année contient. Une année qui a moins de sujets en a moins, sans remplissage. Sans IA, « Voir en stories » joue celles de l'app : choix du coordinateur, pas de Timothe.
- Stories, seuils : 5 jours pour une moyenne ; « peu de jours » dit sous 30 ; 3 mois comparables pour un meilleur mois ; 3 jours pour une série ; 5 jours de la semaine ; 3 retours pour le temps de remonter, sans silence de plus de 7 jours ; 20 jours communs pour deux catégories ; 20 jours dans chaque année pour comparer deux années, seulement entre les dates notées dans les deux.
- Stories, nuits : seulement si une catégorie reçoit la note de la nuit, et sur les journées qui ont leur propre note. Une note estimée vient en partie du sommeil : elle se comparerait à elle-même.
- Stories, contrôle d'une IA : il ne comprend pas le sens. Il refuse un chiffre, une date, un nom ou une citation absents des constats cités, un « meilleur » que rien ne dit, l'inverse d'un écart de tag ou de nuit, une cause sans mot prudent, un conseil et un mot de santé. Une phrase fausse dite autrement peut passer : d'où l'étiquette « IA » et l'avertissement final.
- Stories : une citation prend la couleur de sa journée, comme sur la maquette. Toutes les autres stories de l'app gardent le fond de l'app.
- Récap : 12 photos et vidéos au plus, réparties sur l'année ; pas de partie en dessous de 3, et un filtre pour chaque tag qui en a au moins 3. Toucher une image ouvre sa journée ou sa période.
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
- Dans la saisie, les tags proposés viennent de mots-clés écrits dans l'app et du nom des tags existants, sans IA. Rien ne s'ajoute sans un toucher.
- Une négation dans la même phrase bloque la proposition, et dans le doute rien n'est proposé : « plus de sport » peut vouloir dire deux choses contraires.
- Lieu d'une note : une seule mesure après l'enregistrement, pour la journée en cours seulement, si la personne l'a accepté. L'accord n'est pas dans l'export. Retiré, un lieu ne revient pas tout seul.
- Une journée qui n'a qu'un lieu choisi à la main est gardée. Un lieu mesuré ou repris d'une photo ne suffit pas.
- Un endroit s'appelle par le nom donné par la personne (100 m autour, plus l'imprécision de la mesure, 100 m au plus), sinon par son adresse, sinon par la ville la plus proche. Changer un nom le change partout où il sert.
- Adresse exacte hors ligne : la personne choisit son département, l'app télécharge le fichier (Base Adresse Nationale, 1 à 36 Mo) et n'en garde que l'essentiel. L'adresse vient alors seule, pour tous les lieux à moins de 75 m d'une adresse connue, anciens compris, et passe avant le service du téléphone. Effacer le fichier garde les adresses déjà trouvées. Ces fichiers n'entrent pas dans l'export.
- Un numéro à partir de 5 000 est un repère de la base pour les lieux sans numéro : il n'est pas montré.
- Sinon, adresse exacte demandée au service du téléphone, qui peut l'envoyer à son fournisseur. Coupé au départ. Une fois accepté, les nouveaux lieux sont cherchés ; un ancien, seulement quand on touche « Chercher l'adresse ». Le résultat est gardé et n'est pas redemandé.
- Carte en ligne : coupée au départ, avec son propre accord, hors de l'export. Coupée, MapLibre garde un client qui refuse tout. Activée, l'app ne joint que `tiles.openfreemap.org`, `tiles.maps.eox.at` et `photon.komoot.io`, en HTTPS, et seulement les adresses prévues : le reste est refusé avant la connexion. Elle se présente comme « PixelYear », sans rien dire du téléphone.
- Carte en ligne : la carte s'ouvre autour des lieux de la personne. Les zones demandées peuvent donc laisser deviner où elle va, et l'accord le dit.
- Les rues ne sont demandées qu'à partir du zoom 8 ; de plus loin, la carte hors ligne reste. Le style est celui de l'app, pas celui d'OpenFreeMap : un style lu en ligne pourrait nommer d'autres adresses, et demanderait aussi ses polices et ses images. Un nom dans un alphabet absent des polices de l'app est écrit en français ou en lettres latines si les données le donnent, sinon pas du tout.
- Image satellite : EOxCloudless 2016 seulement, sous CC BY 4.0. Zoom 13 au plus : au-delà, le service agrandit la même image, comparé à Paris et à Singapour le 1er janvier 2027.
- Recherche en ligne : une demande par toucher, jamais à la frappe, sans nouvel essai. Il part les mots, la langue de l'app et le milieu d'une case d'un quart de degré (28 km), pour trier par proximité. De très loin, aucun point ne part. Un texte de plus de 100 caractères n'est pas proposé.
- Une panne, un refus ou une absence de réseau arrête toute demande de la carte jusqu'à « Réessayer », ou la prochaine ouverture de la carte. Les zones déjà gardées restent affichées, la carte hors ligne et les cartes détaillées reviennent dessous.
- Zones gardées : 30 Mo au plus dans `files/mbgl-offline.db`, que MapLibre ouvre aussi, vide, sans la carte en ligne. Effacées d'un toucher, et quand on coupe l'option ; un effacement interrompu se termine à l'ouverture suivante de la carte.
- La carte s'ouvre depuis l'écran Année, par son icône ou « Voir la carte ». Pas de quatrième onglet : la barre en a trois, et un texte agrandi y est déjà réduit pour tenir.
- Carte : une journée compte une fois par endroit. Elle y vaut la moyenne de ses moments d'ici, sinon sa valeur habituelle (note, périodes, estimation). Le nombre dans le rond est celui des jours, notés ou non ; la couleur ne vient que des jours notés, et reste neutre s'il n'y en a aucun.
- Une photo place sa journée là où elle a été prise, même si la journée a été notée ailleurs. Une photo de période compte pour le jour de sa prise de vue si on le connaît, sinon pour aucun jour.
- Carte : aucun endroit n'est regroupé avec un autre. Deux mesures à moins de 50 m sont le même endroit, et un endroit nommé prend tout ce qui l'entoure. Deux taches ne se mélangent que si leurs endroits sont à moins de 28 km, ou à moins de 9 dp à l'écran ; sinon la carte se voit entre elles. Ces groupes ne servent qu'au dessin.
- Aucune note n'est écrite sur la carte : elle est dans la liste, dans le panneau d'un endroit, et dans ce qu'entend un lecteur d'écran.
- Panneau « Dans cette zone » : tiré jusqu'en haut, il garde la zone de mi-hauteur, sinon la liste se viderait en la lisant. Une période est dans la zone si une de ses photos ou un de ses jours y est.
- Un moment ne peut pas encore être mémorable : `MomentRecord.isMemorable` répond non.
- Réunir deux endroits ou corriger un point ne déplace que les notes : les photos restent où elles ont été prises, et le nom y reste aussi. L'annulation vaut jusqu'à la prochaine action groupée ou la fermeture de l'app, et ne touche pas une note changée entre-temps.
- « Voir la liste » donne tous les endroits, quel que soit ce que la carte montre.
- Le lieu d'une photo ne se change pas à la main : l'export ne garde que celui de l'original, et un import effacerait donc le changement. On peut déplacer la journée ou le moment.
- Retirer le lieu choisi à la main d'une journée qui n'avait que lui efface cette journée.
- Cartes détaillées : au format MBTiles et au schéma Shortbread, celui de Geofabrik. On cherche un pays ou une région, et l'app la télécharge. Rien n'est proposé de soi-même. Elles ne sont pas dans l'export. Son catalogue du 1er janvier 2027 en propose 356, dans le monde entier ; quelques pays n'en ont pas.
- La police de la carte dessine les alphabets latin, grec et cyrillique. Sur une carte détaillée, un nom dans un autre alphabet est écrit en anglais si le fichier le donne.
- L'APK n'a le code natif de la carte et de l'IA que pour les téléphones 64 bits. Un téléphone 32 bits garde tout le reste, la liste des lieux comprise, et l'app lui dit ce qui manque.
- Le fond inclus a la même précision partout dans le monde. Sans aucun lieu connu, le choix d'un lieu part du monde entier.
- Recherche : un nom exact passe avant un début de nom, puis comptent les habitants, la distance au centre de la carte et les endroits déjà visités. « London » trouve donc Londres, sauf près du London canadien. Une faute est permise à partir de quatre lettres, deux à partir de neuf, et seulement s'il y a peu de réponses exactes. Les quartiers viennent de GeoNames, inégal selon les pays.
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
- L'IA du téléphone n'écrit que sur une année entière. Un mois et « depuis le début » sont alors faits par l'app, et l'écran le dit.
- Récap par IA : photos décrites. Mesuré hors du dépôt le 2027-01-02 (`essai-photos-decrites`) sur 40 photos libres, avec quatre petits modèles du téléphone. Le meilleur, Gemma 4 E2B, décrit bien 25 photos sur 40 ; il en fallait 34, fixé avant. Rien n'a été ajouté à l'app.
- Récap par IA du téléphone avec les textes de la personne. Mesuré hors du dépôt le 2027-01-02 (`essai-recap-ia/v4`) sur deux années fictives neuves, 42 demandes par modèle, l'app choisissant le sujet et l'IA écrivant une story à la fois. Seuils fixés avant : 5 % de fausses au plus et 70 % d'utiles parmi les acceptées, 40 % d'acceptées. Gemma 4 E4B : 10 acceptées, 3 fausses, 3 utiles. Gemma 4 E2B : 3, 2 et 1. Qwen3.5-4B : 8, 7 et 0. Aucun ne passe, rien n'a été ajouté à l'app. Une seule IA a jugé, et rien n'a tourné sur un téléphone.
- Stories : aucune réponse d'un vrai service n'a encore été lue. Tout a été essayé avec un faux.
- « Créer tous les tags » s'arrête quand on quitte l'app : continuer derrière demanderait un service et une permission de plus.
- Une lecture en cours et ses propositions ne sont pas dans l'export : il faut la relancer après un import. Les tags posés et leur origine y sont.
- Rien n'avertit dans l'app qu'une nouvelle version existe : Internet ne sert qu'au rapport écrit en ligne, à la carte en ligne et aux fichiers demandés.
- IA par API : un modèle sur un ordinateur de la maison demande du HTTPS. Le HTTP en clair est interdit, et la permission d'accès au réseau local d'Android 17 n'est pas demandée : sans elle, l'appel finit en délai dépassé. Pas de réponse au fil de l'eau : on attend le texte entier.

- Carte : vue du monde entier, un nom de pays peut couvrir une petite tache. Le fond s'arrête à environ 500 m de précision : de très près, une tache peut tomber dans l'eau. MapLibre ne recule pas au-delà de la hauteur du monde : si les endroits font presque le tour de la Terre, « Voir tous mes lieux » montre la partie où il y en a le plus.

## Non vérifié
- Aucun vrai service en ligne n'a été appelé : ni vraie clé, ni vraie réponse. Les demandes suivent la documentation lue le 1er janvier 2027.
- Gemini : sa documentation ne dit pas si la réflexion, facturée, entre dans « completion_tokens » de ce format. Le coût réel y est donc annoncé « au moins ».
- Gemini : sa documentation ne dit ni quel champ limite la longueur (`max_tokens` est envoyé), ni la forme de ses identifiants dans la liste (« models/ » est enlevé s'il y est).
- Mistral : les prix sont ceux des pages des modèles Large 4 et Small 4, que les noms en `-latest` sont supposés désigner.
- Carte en ligne : un vrai téléphone, un réseau mobile lent, un vrai refus « trop de demandes » (essayé seulement avec un faux service), et un pays écrit dans un autre alphabet.
- « Créer tous les tags » sur un vrai téléphone : durée, chaleur et batterie pour des centaines de photos.
- Le workflow de release : il ne peut tourner qu'avec un vrai tag. Les contrôles du tag et de l'APK ont été essayés en local, avec un mauvais tag, une mauvaise version et un commit hors de `main`.
- Un vrai téléphone.
- Fluidité : l'émulateur, sans carte graphique, était trop lent pour en juger.
- Android 8 (API 26) et Android 17 (API 37).
- Rappels en veille profonde, avec l'économie de batterie ou après un vrai redémarrage.
- Export avec le vrai sélecteur de fichiers, widget Jours restants posé.
- Stories : réponses d'un vrai service, et forme imposée acceptée par chaque modèle : lue dans leurs documentations, pas essayée.
- Stories : avec un vrai lecteur d'écran, sur un petit écran réel, et fluidité des animations sur un téléphone.
- Lecteur d'écran. La carte a une liste équivalente et une recherche de lieux, testées sans lui. L'appui long et l'épingle n'ont pas d'équivalent pour lui, sauf chercher un lieu ou coller des coordonnées.
- Carte sur un vrai téléphone : fluidité, pincement à deux doigts, temps d'affichage et mémoire des taches. L'émulateur, sans carte graphique, met plusieurs secondes. Un blocage en tournant l'écran y est aussi à surveiller.
- Carte : couleurs des cartes détaillées importées, jamais regardées avec un vrai fichier depuis qu'elles ont changé.
- Carte avec une grande région (Rhône-Alpes : 495 Mo), ou plusieurs à la fois.
- Une vraie vidéo de téléphone : les vidéos de test viennent de ffmpeg. La lecture HDR n'a pas pu être essayée, l'émulateur ne sait pas décoder ce format.
- Favoris : la documentation d'Android ne demande aucun autre accès pour les lire, mais rien ne dit si la galerie OnePlus ou Google Photos remplissent ce champ. À essayer sur le téléphone.
- Photos au format HEIC ou d'un compte Google Photos, et Android 12 et avant pour l'accès aux images.
- Une vraie montre : on ne sait pas si OHealth écrit les phases, ni quand il envoie la nuit. La page « Ce que Santé Connect donne » sert à le vérifier.
- Santé Connect sur Android 13 et avant, où c'est une application à part.
- Contraste : à la note 0,6 le texte atteint 4,48 au lieu des 4,5 conseillés, le maximum avec les deux encres de la charte.

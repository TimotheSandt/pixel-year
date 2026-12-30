# État du projet

Vérifié le 2026-12-30 sur Linux, JDK 21.

## Fait et prouvé

| Sujet | Où | Preuve |
|---|---|---|
| Note d'un critère, clôture, proposition de note globale | `domain/DayRules.kt` | `DayRulesTest` |
| Moyenne, plus haut et plus bas avec leurs dates | `domain/YearStats.kt` | `YearStatsTest` |
| Jours restants, grille par semaines du lundi | `domain/YearCalendar.kt` | `YearCalendarTest`, années 2000 à 2060 |
| Jours mémorables, seuils réglables | `domain/Memorable.kt` | `MemorableTest` |
| Mots et couleurs des notes, lisibilité du texte | `domain/MoodLevel.kt`, `MoodGradient.kt` | `MoodTest` |
| Base locale : journées, critères, notes, moments | `data/`, schéma dans `app/schemas/` | `DatabaseTest` |
| Noter et corriger une journée, note par critère, raison, étoile | `ui/day/DayScreen.kt`, `DayEditor.kt`, `DayViewModel.kt` | `PixelYearAppTest`, `DayEditorStateTest` |
| Moments : ajouter, modifier, supprimer | `ui/day/MomentsScreen.kt` | `PixelYearAppTest` |
| Clôture : la moyenne des moments est proposée, à valider | `ui/day/ClosingScreen.kt` | `PixelYearAppTest` |
| Hier non noté, passage de minuit | `TodayScreen` dans `DayScreen.kt` | `PixelYearAppTest` |
| Rappel vers 21 h 30, une relance le lendemain vers 9 h | `domain/ReminderRules.kt`, `reminder/` | `ReminderRulesTest`, `RemindersTest` |
| Onglets Année et Mémorables : écrans d'attente | `ui/PixelYearApp.kt` | `PixelYearAppTest` |
| Thème clair et sombre, polices | `ui/theme/` | captures Robolectric relues à la main, pas de test |
| Permissions : notifications et redémarrage seulement ; sauvegarde désactivée | `AndroidManifest.xml` | `PrivacyTest` |

## Choix à connaître
- La proposition de note globale est la moyenne de **tous** les moments, y compris ceux qui visent un critère, comme sur la maquette.
- Si une note extrême est atteinte plusieurs fois dans l'année, toutes ses dates sont gardées.
- Une journée non close peut être mémorable si elle a été marquée à la main.
- Corriger la note globale ne change pas les critères qui ont leur propre note.
- Le transfert vers un nouveau téléphone est bloqué lui aussi, pas seulement le cloud : sans export, changer de téléphone perd les données.

- Rien n'est écrit avant d'appuyer sur Enregistrer, sauf l'étoile et les moments. Un brouillon reste attaché à son jour, même si minuit passe.
- Un critère réglé exactement sur la note globale la suit de nouveau après l'enregistrement.
- Le rappel n'a pas d'alarme exacte : il arrive entre 21 h 30 et 21 h 40, plus tard si le téléphone est en veille profonde. Un redémarrage ou un changement d'heure dans la soirée ne le perd pas : il sonne alors tout de suite. Arrivé après minuit, il est abandonné et la relance de 9 h prend le relais.
- La permission de notifier est proposée une seule fois, après une journée enregistrée. Refusée, l'app marche normalement.
- Au lecteur d'écran, le curseur avance par pas de 0,5.

## Manque
- Écrans Année et Mémorables ; réglages, dont l'heure du rappel ; widgets ; export.
- Une journée plus ancienne qu'hier ne peut pas encore être ouverte.
- Les seuils des jours mémorables sont des paramètres du code : rien ne les enregistre encore.
- Pas de build de release ni de clé de signature stable.

## Non vérifié
- Lancement sur un vrai téléphone ou un émulateur : seulement simulé avec Robolectric (API 36).
- Android 8 (API 26) et Android 17 (API 37).
- Rappel sur un vrai téléphone : veille profonde, économie de batterie, redémarrage.
- Lecteur d'écran, icône de l'app sur l'écran d'accueil.
- Contraste : à la note 0,6 le texte atteint 4,48 au lieu des 4,5 conseillés, le maximum avec les deux encres de la charte.

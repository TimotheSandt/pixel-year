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
| Trois onglets d'attente | `ui/PixelYearApp.kt` | `PixelYearAppTest` |
| Thème clair et sombre, polices | `ui/theme/` | captures Robolectric relues à la main, pas de test |
| Aucune permission, sauvegarde désactivée | `AndroidManifest.xml` | `PrivacyTest` |

## Choix à connaître
- La proposition de note globale est la moyenne de **tous** les moments, y compris ceux qui visent un critère, comme sur la maquette.
- Si une note extrême est atteinte plusieurs fois dans l'année, toutes ses dates sont gardées.
- Une journée non close peut être mémorable si elle a été marquée à la main.
- Corriger la note globale ne change pas les critères qui ont leur propre note.
- Le transfert vers un nouveau téléphone est bloqué lui aussi, pas seulement le cloud : sans export, changer de téléphone perd les données.

## Manque
- Écrans Aujourd'hui, Année et Mémorables ; réglages ; widgets ; rappel quotidien ; export.
- La base n'est pas encore ouverte par l'app : aucun écran ne s'en sert.
- Les seuils des jours mémorables sont des paramètres du code : rien ne les enregistre encore.
- Les mots des notes n'ont pas encore leur texte dans `strings.xml`.
- Pas de build de release ni de clé de signature stable.

## Non vérifié
- Lancement sur un vrai téléphone ou un émulateur : seulement simulé avec Robolectric (API 36).
- Android 8 (API 26) et Android 17 (API 37).
- Lecteur d'écran, icône de l'app sur l'écran d'accueil.
- Contraste : à la note 0,6 le texte atteint 4,48 au lieu des 4,5 conseillés, le maximum avec les deux encres de la charte.

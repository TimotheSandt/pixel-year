package fr.timothesandt.pixelyear

import fr.timothesandt.pixelyear.reminder.CategoryReminders
import kotlinx.coroutines.runBlocking

/**
 * À la fin d'un test qui a ouvert l'app : attend ce qu'elle a lancé en fond, puis ferme la base. Sinon ce travail trouverait la
 * base fermée, et son erreur ferait échouer le test suivant.
 */
fun PixelYearApplication.closeAfterWork() {
    runBlocking {
        categoryReminders.sync(CategoryReminders.Sync.MISSING_ONLY).join()
        widgets.refresh().join()
        recaps.check().join()
    }
    database.close()
}

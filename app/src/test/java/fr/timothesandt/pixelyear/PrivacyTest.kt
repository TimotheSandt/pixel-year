package fr.timothesandt.pixelyear

import android.Manifest
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PrivacyTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `l'app ne demande que les rappels et la lecture du sommeil des images et des videos avec leur lieu et la position pendant l'usage et Internet, jamais l'etat du reseau ni une ecriture`() {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        // Les bibliothèques AndroidX déclarent une permission interne, préfixée par le nom du paquet.
        val requested = info.requestedPermissions.orEmpty().filterNot { it.startsWith(context.packageName) }
        assertEquals(
            setOf(
                // Seulement pour le rapport écrit en ligne et les fichiers demandés : voir NetworkRulesTest.
                Manifest.permission.INTERNET,
                Manifest.permission.POST_NOTIFICATIONS,
                Manifest.permission.RECEIVE_BOOT_COMPLETED,
                "android.permission.health.READ_SLEEP",
                "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND",
                Manifest.permission.ACCESS_MEDIA_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            ),
            requested.toSet(),
        )
    }

    @Test
    fun `la sauvegarde Android est desactivee`() {
        assertEquals(0, context.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
    }
}

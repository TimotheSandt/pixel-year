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
    fun `l'app ne demande que ce qu'il faut au rappel, jamais Internet`() {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        // Les bibliothèques AndroidX déclarent une permission interne, préfixée par le nom du paquet.
        val requested = info.requestedPermissions.orEmpty().filterNot { it.startsWith(context.packageName) }
        assertEquals(
            setOf(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.RECEIVE_BOOT_COMPLETED),
            requested.toSet(),
        )
    }

    @Test
    fun `la sauvegarde Android est desactivee`() {
        assertEquals(0, context.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
    }
}

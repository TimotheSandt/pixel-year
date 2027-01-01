package fr.timothesandt.pixelyear.online

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Les clés d'API, chiffrées par une clé qui ne quitte jamais l'Android Keystore. Elles ne sont ni dans la base, ni dans
 * l'export, et ne se relisent que pour un envoi.
 */
class KeyVault(context: Context) {
    private val preferences = context.getSharedPreferences("online_keys", Context.MODE_PRIVATE)

    /** Remplacé dans les tests : Robolectric n'a pas d'Android Keystore. */
    internal var secret: () -> SecretKey = ::androidSecret

    fun save(service: OnlineService, key: String) {
        val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, secret()) }
        val sealed = cipher.iv.encoded() + ":" + cipher.doFinal(key.toByteArray()).encoded()
        preferences.edit {
            putString(service.name, sealed)
            // Assez pour la reconnaître. Une clé courte n'en montre rien.
            putString(service.name + ENDING, if (key.length >= LONG) key.takeLast(4) else "")
        }
    }

    /** La fin de la clé, vide si elle est trop courte pour en montrer un bout, ou nul s'il n'y a pas de clé. */
    fun ending(service: OnlineService): String? = if (preferences.contains(service.name)) preferences.getString(service.name + ENDING, "") else null

    /** Nul s'il n'y en a pas, ou si elle ne se déchiffre plus (données copiées d'un autre téléphone) : elle est alors effacée. */
    fun read(service: OnlineService): String? {
        val (iv, sealed) = preferences.getString(service.name, null)?.split(':')?.takeIf { it.size == 2 } ?: return null
        return try {
            val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(TAG_BITS, iv.decoded())) }
            String(cipher.doFinal(sealed.decoded()))
        } catch (_: GeneralSecurityException) {
            delete(service)
            null
        } catch (_: IllegalArgumentException) {
            delete(service)
            null
        }
    }

    fun delete(service: OnlineService) = preferences.edit(commit = true) {
        remove(service.name)
        remove(service.name + ENDING)
    }

    private fun androidSecret(): SecretKey {
        val store = KeyStore.getInstance(STORE).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).apply { init(spec) }.generateKey()
    }

    private fun ByteArray.encoded() = Base64.encodeToString(this, Base64.NO_WRAP)
    private fun String.decoded() = Base64.decode(this, Base64.NO_WRAP)

    private companion object {
        const val STORE = "AndroidKeyStore"
        const val ALIAS = "online_keys"
        const val CIPHER = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
        const val ENDING = "_ending"
        const val LONG = 20
    }
}

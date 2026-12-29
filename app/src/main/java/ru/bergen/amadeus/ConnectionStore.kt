package ru.bergen.amadeus

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties.*
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.connections by preferencesDataStore("connections")
internal object Vault {
    private const val alias = "amadeus.connections.v1"
    private const val store = "AndroidKeyStore"
    @Synchronized private fun key(create: Boolean): SecretKey {
        val keys = KeyStore.getInstance(store).apply { load(null) }
        (keys.getKey(alias, null) as? SecretKey)?.let { return it }
        check(create)
        val spec = KeyGenParameterSpec.Builder(alias, PURPOSE_ENCRYPT or PURPOSE_DECRYPT)
            .setBlockModes(BLOCK_MODE_GCM).setEncryptionPaddings(ENCRYPTION_PADDING_NONE).setKeySize(256).build()
        return KeyGenerator.getInstance(KEY_ALGORITHM_AES, store).apply { init(spec) }.generateKey()
    }

    private fun Profile.binding() = "${provider.slot}|$id|$studio|$base".toByteArray()

    fun seal(profile: Profile, token: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        cipher.updateAAD(profile.binding())
        return Base64.encodeToString(cipher.iv + cipher.doFinal(token.toByteArray()), Base64.NO_WRAP)
    }

    fun open(profile: Profile, encoded: String): String {
        val data = Base64.decode(encoded, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, data, 0, 12))
        cipher.updateAAD(profile.binding())
        return cipher.doFinal(data, 12, data.size - 12).decodeToString()
    }
}

data class Registry(val profiles: Map<Provider, Profile> = emptyMap(), val activeId: String? = null) {
    val active get() = profiles.values.find { it.id == activeId }
}

class ConnectionStore(context: Context, private val scope: String = "") {
    private val activeKey = stringPreferencesKey(scope + "activeId")
    private val Provider.row get() = stringPreferencesKey(scope + slot)
    private val Provider.secret get() = stringPreferencesKey(scope + "$slot.key")
    private val data = context.applicationContext.connections

    suspend fun load(): Registry {
        val prefs = data.data.first()
        val rows = Provider.entries.mapNotNull { p ->
            val json = JSONObject(prefs[p.row] ?: return@mapNotNull null)
            if (json.getBoolean("studio")) return@mapNotNull null
            p to Profile(p, json.getString("id"), json.getString("name"), json.getString("base"),
                json.getBoolean("studio"), prefs[p.secret] != null, json.getString("model"))
        }
        return Registry(rows.toMap(), prefs[activeKey])
    }

    private fun Profile.json() = JSONObject().put("id", id).put("name", name).put("base", base)
        .put("studio", studio).put("model", model).toString()

    suspend fun save(p: Provider, previous: Profile?, name: String, url: String, studio: Boolean, token: String) {
        val custom = p == Provider.Compatible
        val base = if (custom) url.trim().trimEnd('/') else p.base
        val same = previous?.takeIf { it.base == base && it.studio == studio }
        if ((!custom && token.isEmpty() && same?.hasKey != true) || token.length > 4096 ||
            token.any { it !in '!'..'~' }) throw Notice(R.string.key_format)
        val title = if (custom) name.trim().take(80).ifEmpty { if (studio) "LM Studio" else "OpenAI Compatible" } else p.label
        val keep = token.isEmpty() && same?.hasKey == true
        val profile = Profile(p, p.fixedId.ifEmpty { same?.id ?: UUID.randomUUID().toString() }, title,
            base, studio, token.isNotEmpty() || keep, if (token.isEmpty()) same?.model.orEmpty() else "")
        profile.validate()
        val sealed = if (token.isNotEmpty()) Vault.seal(profile, token) else null
        data.edit {
            if (sealed != null) it[p.secret] = sealed else if (!keep) it.remove(p.secret)
            it[p.row] = profile.json()
            if (it[activeKey] == previous?.id && profile.model.isEmpty()) it.remove(activeKey)
        }
    }

    suspend fun token(profile: Profile): String {
        profile.validate()
        if (!profile.hasKey && profile.provider == Provider.Compatible) return ""
        return Vault.open(profile, checkNotNull(data.data.first()[profile.provider.secret]))
    }

    suspend fun remove(profile: Profile) {
        data.edit {
            it.remove(profile.provider.row)
            it.remove(profile.provider.secret)
            if (it[activeKey] == profile.id) it.remove(activeKey)
        }
    }

    suspend fun activate(profile: Profile, model: String) {
        data.edit {
            it[profile.provider.row] = profile.copy(model = model).json()
            it[activeKey] = profile.id
        }
    }
}

package tool.yike2api

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object Crypto {
    private const val ALIAS = "yike2api_master"

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore")
        ks.load(null)
        val entry = ks.getEntry(ALIAS, null)
        if (entry is KeyStore.SecretKeyEntry) return entry.secretKey
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    fun encrypt(plain: ByteArray): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val body = cipher.doFinal(plain)
        val all = ByteArray(iv.size + body.size)
        System.arraycopy(iv, 0, all, 0, iv.size)
        System.arraycopy(body, 0, all, iv.size, body.size)
        return Base64.encodeToString(all, Base64.NO_WRAP)
    }

    fun decrypt(blob: String): ByteArray {
        val all = Base64.decode(blob, Base64.NO_WRAP)
        val iv = all.copyOfRange(0, 12)
        val body = all.copyOfRange(12, all.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(body)
    }

    fun sha256(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }
}

class Settings(ctx: Context) {
    private val sp: SharedPreferences = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var bindAll: Boolean
        get() = sp.getBoolean("bindAll", false)
        set(value) { sp.edit().putBoolean("bindAll", value).apply() }

    var port: Int
        get() = sp.getInt("port", 8789)
        set(value) { sp.edit().putInt("port", value).apply() }

    var localNoAuth: Boolean
        get() = sp.getBoolean("localNoAuth", true)
        set(value) { sp.edit().putBoolean("localNoAuth", value).apply() }

    var skEnabled: Boolean
        get() = sp.getBoolean("skEnabled", true)
        set(value) { sp.edit().putBoolean("skEnabled", value).apply() }

    var defaultKey: String
        get() = sp.getString("defaultKey", "sk-yike2api") ?: "sk-yike2api"
        set(value) { sp.edit().putString("defaultKey", value).apply() }

    var keysJson: String
        get() = sp.getString("keys", "[]") ?: "[]"
        set(value) { sp.edit().putString("keys", value).apply() }

    var responsesEnabled: Boolean
        get() = sp.getBoolean("responses", false)
        set(value) { sp.edit().putBoolean("responses", value).apply() }

    var fallbackUnknown: Boolean
        get() = sp.getBoolean("fallback", false)
        set(value) { sp.edit().putBoolean("fallback", value).apply() }

    var defaultModel: String
        get() = sp.getString("defaultModel", "") ?: ""
        set(value) { sp.edit().putString("defaultModel", value).apply() }

    var keepAlive: Int
        get() = sp.getInt("keepAlive", 1)
        set(value) { sp.edit().putInt("keepAlive", value).apply() }

    var silentAudio: Boolean
        get() = sp.getBoolean("silentAudio", false)
        set(value) { sp.edit().putBoolean("silentAudio", value).apply() }

    var pixelWindow: Boolean
        get() = sp.getBoolean("pixel", false)
        set(value) { sp.edit().putBoolean("pixel", value).apply() }

    var wakeLock: Boolean
        get() = sp.getBoolean("wakelock", false)
        set(value) { sp.edit().putBoolean("wakelock", value).apply() }

    var autoRetry: Boolean
        get() = sp.getBoolean("autoRetry", false)
        set(value) { sp.edit().putBoolean("autoRetry", value).apply() }

    var appLock: Boolean
        get() = sp.getBoolean("appLock", false)
        set(value) { sp.edit().putBoolean("appLock", value).apply() }

    var pinHash: String
        get() = sp.getString("pinHash", "") ?: ""
        set(value) { sp.edit().putString("pinHash", value).apply() }

    var darkMode: Int
        get() = sp.getInt("darkMode", 0)
        set(value) { sp.edit().putInt("darkMode", value).apply() }

    var developer: Boolean
        get() = sp.getBoolean("developer", false)
        set(value) { sp.edit().putBoolean("developer", value).apply() }
}

object Stats {
    val total = AtomicLong()
    val ok = AtomicLong()
    val fail = AtomicLong()
    val limited = AtomicLong()
    val tokens = AtomicLong()
    val startedAt = AtomicLong(System.currentTimeMillis())

    fun reset() {
        total.set(0)
        ok.set(0)
        fail.set(0)
        limited.set(0)
        tokens.set(0)
        startedAt.set(System.currentTimeMillis())
    }
}

class App : Application() {
    lateinit var settings: Settings
    lateinit var accounts: AccountStore
    lateinit var server: GatewayServer

    override fun onCreate() {
        super.onCreate()
        instance = this
        settings = Settings(this)
        accounts = AccountStore(this)
        server = GatewayServer(this)
    }

    companion object {
        lateinit var instance: App
    }
}

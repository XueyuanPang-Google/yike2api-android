package tool.yike2api

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Account(
    val id: String,
    val token: String,
    val uid: String,
    val nick: String,
    val unit: String,
    var status: String,
    var lastUsed: Long,
    var enabled: Boolean
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("token", token)
        .put("uid", uid)
        .put("nick", nick)
        .put("unit", unit)
        .put("status", status)
        .put("lastUsed", lastUsed)
        .put("enabled", enabled)

    companion object {
        fun from(o: JSONObject): Account = Account(
            o.optString("id", UUID.randomUUID().toString()),
            o.optString("token"),
            o.optString("uid"),
            o.optString("nick"),
            o.optString("unit"),
            o.optString("status", "ok"),
            o.optLong("lastUsed", 0L),
            o.optBoolean("enabled", true)
        )
    }
}

class AccountStore(ctx: Context) {
    private val file = File(ctx.filesDir, "accounts.dat")
    private val lock = Any()
    private var items: MutableList<Account> = ArrayList()

    init {
        load()
    }

    private fun load() {
        synchronized(lock) {
            items = ArrayList()
            if (!file.exists()) return
            val text = try {
                String(Crypto.decrypt(file.readText()))
            } catch (_: Exception) {
                file.readText()
            }
            try {
                val arr = JSONArray(text)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    if (o.optString("token").isNotEmpty()) items.add(Account.from(o))
                }
            } catch (_: Exception) {
                items = ArrayList()
            }
        }
    }

    private fun save() {
        val arr = JSONArray()
        items.forEach { arr.put(it.toJson()) }
        try {
            file.writeText(Crypto.encrypt(arr.toString().toByteArray()))
        } catch (_: Exception) {
            file.writeText(arr.toString())
        }
    }

    fun list(): List<Account> = synchronized(lock) { items.toList() }

    fun usables(): List<Account> = synchronized(lock) {
        items.filter { it.enabled && it.status != "invalid" }.sortedBy { it.lastUsed }
    }

    fun add(token: String, uid: String, nick: String, unit: String): Account = synchronized(lock) {
        val index = items.indexOfFirst { (uid.isNotEmpty() && it.uid == uid) || it.token == token }
        val account = Account(
            if (index >= 0) items[index].id else UUID.randomUUID().toString(),
            token,
            uid,
            nick,
            unit,
            "ok",
            if (index >= 0) items[index].lastUsed else 0L,
            true
        )
        if (index >= 0) items[index] = account else items.add(account)
        save()
        account
    }

    fun remove(id: String) {
        synchronized(lock) {
            items.removeAll { it.id == id }
            save()
        }
    }

    fun setEnabled(id: String, value: Boolean) {
        synchronized(lock) {
            items.firstOrNull { it.id == id }?.enabled = value
            save()
        }
    }

    fun mark(id: String, status: String) {
        synchronized(lock) {
            items.firstOrNull { it.id == id }?.let {
                it.status = status
                it.lastUsed = System.currentTimeMillis()
                save()
            }
        }
    }

    fun touch(id: String) {
        synchronized(lock) {
            items.firstOrNull { it.id == id }?.lastUsed = System.currentTimeMillis()
        }
    }

    fun export(): String = synchronized(lock) {
        val arr = JSONArray()
        items.forEach { arr.put(it.toJson()) }
        arr.toString(2)
    }

    fun import(json: String): Int = synchronized(lock) {
        var count = 0
        try {
            val arr = JSONArray(json)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val token = o.optString("token")
                if (token.isEmpty()) continue
                items.add(Account.from(o))
                count++
            }
            save()
        } catch (_: Exception) {
        }
        count
    }
}

data class KeyItem(
    val id: String,
    val name: String,
    val key: String,
    var enabled: Boolean,
    var lastUsed: Long
)

object Keys {
    fun list(): MutableList<KeyItem> {
        val out = ArrayList<KeyItem>()
        try {
            val arr = JSONArray(App.instance.settings.keysJson)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(
                    KeyItem(
                        o.optString("id"),
                        o.optString("name"),
                        o.optString("key"),
                        o.optBoolean("enabled", true),
                        o.optLong("lastUsed", 0L)
                    )
                )
            }
        } catch (_: Exception) {
        }
        return out
    }

    private fun save(items: List<KeyItem>) {
        val arr = JSONArray()
        items.forEach {
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("name", it.name)
                    .put("key", it.key)
                    .put("enabled", it.enabled)
                    .put("lastUsed", it.lastUsed)
            )
        }
        App.instance.settings.keysJson = arr.toString()
    }

    fun add(name: String, key: String) {
        val items = list()
        items.add(KeyItem(UUID.randomUUID().toString(), name, key, true, 0L))
        save(items)
    }

    fun remove(id: String) {
        save(list().filter { it.id != id })
    }

    fun setEnabled(id: String, value: Boolean) {
        val items = list()
        items.firstOrNull { it.id == id }?.enabled = value
        save(items)
    }

    fun valid(candidate: String): Boolean {
        if (candidate.isEmpty()) return false
        val settings = App.instance.settings
        if (candidate == settings.defaultKey) return true
        return list().any { it.enabled && it.key == candidate }
    }

    fun random(): String {
        val chars = "0123456789abcdef"
        val sb = StringBuilder("sk-yike-")
        repeat(32) { sb.append(chars[(Math.random() * 16).toInt()]) }
        return sb.toString()
    }
}

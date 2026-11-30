package com.hypercat.ai.agent

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * App-private, device-local store. User content is encrypted with an Android Keystore AES-GCM key.
 * Search decrypts a bounded local candidate set in memory; plaintext is never written to SQLite.
 */
internal class AgentLocalDataStore(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "hypercat_agent_local.db", null, 1) {

    data class StoredEntry(
        val id: String,
        val category: String,
        val encryptedPayload: ByteArray,
        val source: String,
        val confidence: Float,
        val createdAt: Long,
        val updatedAt: Long,
        val pinned: Boolean
    )

    data class StoredKnowledge(
        val id: String,
        val encryptedTitle: ByteArray,
        val encryptedBody: ByteArray,
        val source: String,
        val sourceType: String,
        val updatedAt: Long
    )

    data class StoredApproval(
        val id: String,
        val toolId: String,
        val encryptedPayload: ByteArray,
        val risk: String,
        val status: String,
        val createdAt: Long,
        val expiresAt: Long
    )

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE memories (
                id TEXT PRIMARY KEY NOT NULL,
                category TEXT NOT NULL,
                payload BLOB NOT NULL,
                source TEXT NOT NULL,
                confidence REAL NOT NULL,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                pinned INTEGER NOT NULL DEFAULT 0
            )"""
        )
        db.execSQL(
            """CREATE TABLE knowledge (
                id TEXT PRIMARY KEY NOT NULL,
                title BLOB NOT NULL,
                body BLOB NOT NULL,
                source TEXT NOT NULL,
                source_type TEXT NOT NULL,
                updated_at INTEGER NOT NULL
            )"""
        )
        db.execSQL(
            """CREATE TABLE approvals (
                id TEXT PRIMARY KEY NOT NULL,
                tool_id TEXT NOT NULL,
                payload BLOB NOT NULL,
                risk TEXT NOT NULL,
                status TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                expires_at INTEGER NOT NULL
            )"""
        )
        db.execSQL("CREATE INDEX memories_updated_idx ON memories(updated_at DESC)")
        db.execSQL("CREATE INDEX knowledge_updated_idx ON knowledge(updated_at DESC)")
        db.execSQL("CREATE INDEX approvals_status_idx ON approvals(status, expires_at)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun putMemory(entry: StoredEntry) {
        val values = ContentValues().apply {
            put("id", entry.id); put("category", entry.category); put("payload", entry.encryptedPayload)
            put("source", entry.source); put("confidence", entry.confidence)
            put("created_at", entry.createdAt); put("updated_at", entry.updatedAt)
            put("pinned", if (entry.pinned) 1 else 0)
        }
        writableDatabase.insertWithOnConflict("memories", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun memories(limit: Int = 300): List<StoredEntry> =
        readableDatabase.query("memories", null, null, null, null, null, "pinned DESC, updated_at DESC", limit.coerceIn(1, 1000).toString())
            .use { cursor ->
                buildList {
                    while (cursor.moveToNext()) add(
                        StoredEntry(
                            cursor.getString(cursor.getColumnIndexOrThrow("id")),
                            cursor.getString(cursor.getColumnIndexOrThrow("category")),
                            cursor.getBlob(cursor.getColumnIndexOrThrow("payload")),
                            cursor.getString(cursor.getColumnIndexOrThrow("source")),
                            cursor.getFloat(cursor.getColumnIndexOrThrow("confidence")),
                            cursor.getLong(cursor.getColumnIndexOrThrow("created_at")),
                            cursor.getLong(cursor.getColumnIndexOrThrow("updated_at")),
                            cursor.getInt(cursor.getColumnIndexOrThrow("pinned")) != 0
                        )
                    )
                }
            }

    fun deleteMemory(id: String): Boolean = writableDatabase.delete("memories", "id=?", arrayOf(id)) > 0

    fun clearMemories() {
        writableDatabase.delete("memories", null, null)
    }

    fun putKnowledge(item: StoredKnowledge) {
        val values = ContentValues().apply {
            put("id", item.id); put("title", item.encryptedTitle); put("body", item.encryptedBody)
            put("source", item.source); put("source_type", item.sourceType); put("updated_at", item.updatedAt)
        }
        writableDatabase.insertWithOnConflict("knowledge", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun knowledge(limit: Int = 200): List<StoredKnowledge> =
        readableDatabase.query("knowledge", null, null, null, null, null, "updated_at DESC", limit.coerceIn(1, 500).toString())
            .use { cursor ->
                buildList {
                    while (cursor.moveToNext()) add(
                        StoredKnowledge(
                            cursor.getString(cursor.getColumnIndexOrThrow("id")),
                            cursor.getBlob(cursor.getColumnIndexOrThrow("title")),
                            cursor.getBlob(cursor.getColumnIndexOrThrow("body")),
                            cursor.getString(cursor.getColumnIndexOrThrow("source")),
                            cursor.getString(cursor.getColumnIndexOrThrow("source_type")),
                            cursor.getLong(cursor.getColumnIndexOrThrow("updated_at"))
                        )
                    )
                }
            }

    fun deleteKnowledge(id: String): Boolean = writableDatabase.delete("knowledge", "id=?", arrayOf(id)) > 0

    fun clearKnowledge() { writableDatabase.delete("knowledge", null, null) }

    fun putApproval(item: StoredApproval) {
        val values = ContentValues().apply {
            put("id", item.id); put("tool_id", item.toolId); put("payload", item.encryptedPayload)
            put("risk", item.risk); put("status", item.status)
            put("created_at", item.createdAt); put("expires_at", item.expiresAt)
        }
        writableDatabase.insertWithOnConflict("approvals", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun approval(id: String): StoredApproval? =
        readableDatabase.query("approvals", null, "id=?", arrayOf(id), null, null, null, "1").use { cursor ->
            if (!cursor.moveToFirst()) null else StoredApproval(
                cursor.getString(cursor.getColumnIndexOrThrow("id")),
                cursor.getString(cursor.getColumnIndexOrThrow("tool_id")),
                cursor.getBlob(cursor.getColumnIndexOrThrow("payload")),
                cursor.getString(cursor.getColumnIndexOrThrow("risk")),
                cursor.getString(cursor.getColumnIndexOrThrow("status")),
                cursor.getLong(cursor.getColumnIndexOrThrow("created_at")),
                cursor.getLong(cursor.getColumnIndexOrThrow("expires_at"))
            )
        }

    fun updateApprovalStatus(id: String, status: String): Boolean {
        val values = ContentValues().apply { put("status", status) }
        return writableDatabase.update("approvals", values, "id=?", arrayOf(id)) > 0
    }

    /** Atomically claims an approved action so the same approval cannot execute twice. */
    fun consumeApproval(id: String, expectedToolId: String, now: Long): StoredApproval? {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val item = approval(id) ?: return null
            if (item.status != "APPROVED" || item.expiresAt < now || item.toolId != expectedToolId) return null
            val changed = db.update(
                "approvals",
                ContentValues().apply { put("status", "CONSUMED") },
                "id=? AND tool_id=? AND status=? AND expires_at>=?",
                arrayOf(id, expectedToolId, "APPROVED", now.toString())
            )
            if (changed != 1) return null
            db.setTransactionSuccessful()
            return item
        } finally {
            db.endTransaction()
        }
    }

    fun pendingApprovals(now: Long): List<StoredApproval> =
        readableDatabase.query("approvals", null, "status=? AND expires_at>?", arrayOf("PENDING", now.toString()), null, null, "created_at ASC", "100")
            .use { cursor ->
                buildList {
                    while (cursor.moveToNext()) add(
                        StoredApproval(
                            cursor.getString(cursor.getColumnIndexOrThrow("id")),
                            cursor.getString(cursor.getColumnIndexOrThrow("tool_id")),
                            cursor.getBlob(cursor.getColumnIndexOrThrow("payload")),
                            cursor.getString(cursor.getColumnIndexOrThrow("risk")),
                            cursor.getString(cursor.getColumnIndexOrThrow("status")),
                            cursor.getLong(cursor.getColumnIndexOrThrow("created_at")),
                            cursor.getLong(cursor.getColumnIndexOrThrow("expires_at"))
                        )
                    )
                }
            }
}

/** Small Keystore wrapper; GCM IV is stored with each ciphertext, never with plaintext. */
internal object AgentLocalVault {
    private const val KEY_ALIAS = "hypercat_agent_local_v1"
    private const val IV_LENGTH = 12
    private const val TAG_BITS = 128

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    fun encrypt(value: String): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return cipher.iv + encrypted
    }

    fun decrypt(value: ByteArray): String {
        require(value.size > IV_LENGTH) { "Invalid encrypted local payload" }
        val iv = value.copyOfRange(0, IV_LENGTH)
        val encrypted = value.copyOfRange(IV_LENGTH, value.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, iv))
        return cipher.doFinal(encrypted).toString(Charsets.UTF_8)
    }
}

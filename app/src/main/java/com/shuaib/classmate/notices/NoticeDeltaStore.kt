package com.shuaib.classmate.notices

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * Telegram-inspired local SQLite storage & delta sync cursor for `classmate.notices`.
 *
 * Uses `updated_at` (indexed via `notices_batch_updated_idx(batch_id, updated_at desc)`)
 * so delta refreshes catch new notices, edits, AI enrichments, and soft-deletes in one tiny query.
 *
 * - Writes run on a dedicated single background queue (`storageQueue`).
 * - WAL mode keeps reads fast and non-blocking alongside writes.
 */
object NoticeDeltaStore {

    data class SyncMeta(
        val lastSyncedAt: String,
        val lastFullSyncMs: Long
    )

    private const val DB_NAME = "classmate_notices_delta.db"
    private const val DB_VERSION = 3
    private const val TABLE_NOTICES = "notices_delta"
    private const val TABLE_META = "sync_meta"

    private val storageQueue = Executors.newSingleThreadExecutor { r ->
        Thread(r, "NoticeDeltaStorage").apply { isDaemon = true }
    }

    @Volatile
    private var dbHelper: Helper? = null

    private fun helper(context: Context): Helper {
        return dbHelper ?: synchronized(this) {
            dbHelper ?: Helper(context.applicationContext).also { dbHelper = it }
        }
    }

    private class Helper(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {
        override fun onConfigure(db: SQLiteDatabase) {
            super.onConfigure(db)
            runCatching { db.enableWriteAheadLogging() }
        }

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS $TABLE_NOTICES (
                    id TEXT PRIMARY KEY,
                    batch_id TEXT NOT NULL,
                    published_at TEXT NOT NULL,
                    raw_json TEXT NOT NULL,
                    author_json TEXT,
                    state_json TEXT,
                    read_json TEXT,
                    previews_json TEXT,
                    poll_json TEXT,
                    attachments_json TEXT,
                    translation_json TEXT
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_notices_delta_batch_pub ON $TABLE_NOTICES(batch_id, published_at DESC, id DESC)"
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS $TABLE_META (
                    batch_id TEXT PRIMARY KEY,
                    last_synced_at TEXT NOT NULL,
                    last_full_sync_ms INTEGER NOT NULL
                )
                """.trimIndent()
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            db.execSQL("DROP TABLE IF EXISTS $TABLE_NOTICES")
            db.execSQL("DROP TABLE IF EXISTS $TABLE_META")
            onCreate(db)
        }
    }

    fun deleteByIdsAsync(context: Context, ids: List<String>) {
        if (ids.isEmpty()) return
        val appCtx = context.applicationContext
        val snapshot = ids.toList()
        storageQueue.execute {
            runCatching {
                val db = helper(appCtx).writableDatabase
                db.beginTransaction()
                try {
                    for (id in snapshot) {
                        db.delete(TABLE_NOTICES, "id = ?", arrayOf(id))
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            }
        }
    }

    fun clearSyncCursor(context: Context, batchId: String) {
        if (batchId.isBlank()) return
        val appCtx = context.applicationContext
        storageQueue.execute {
            runCatching {
                helper(appCtx).writableDatabase.delete(TABLE_META, "batch_id = ?", arrayOf(batchId))
            }
        }
    }

    fun getSyncMeta(context: Context, batchId: String): SyncMeta? {
        if (batchId.isBlank()) return null
        return runCatching {
            val db = helper(context).readableDatabase
            db.rawQuery(
                "SELECT last_synced_at, last_full_sync_ms FROM $TABLE_META WHERE batch_id = ? LIMIT 1",
                arrayOf(batchId)
            ).use { cursor ->
                if (cursor.moveToFirst()) {
                    val syncedAt = cursor.getString(0).orEmpty()
                    val fullMs = cursor.getLong(1)
                    if (syncedAt.isNotBlank()) SyncMeta(syncedAt, fullMs) else null
                } else null
            }
        }.getOrNull()
    }

    fun loadSnapshot(context: Context, batchId: String, limit: Int = 80): NoticeCachedPayload? {
        if (batchId.isBlank()) return null
        return runCatching {
            val db = helper(context).readableDatabase
            val notices = mutableListOf<JSONObject>()
            val authors = mutableMapOf<String, JSONObject>()
            val states = mutableMapOf<String, JSONObject>()
            val reads = mutableMapOf<String, JSONObject>()
            val previews = mutableMapOf<String, List<JSONObject>>()
            val polls = mutableMapOf<String, JSONObject>()
            val attachments = mutableMapOf<String, List<JSONObject>>()
            val translations = mutableMapOf<String, JSONObject>()

            db.rawQuery(
                """
                SELECT id, raw_json, author_json, state_json, read_json, previews_json, poll_json, attachments_json, translation_json
                FROM $TABLE_NOTICES
                WHERE batch_id = ?
                ORDER BY published_at DESC, id DESC
                LIMIT ?
                """.trimIndent(),
                arrayOf(batchId, limit.toString())
            ).use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    val raw = runCatching { JSONObject(c.getString(1)) }.getOrNull() ?: continue
                    notices.add(raw)

                    c.getString(2)?.takeIf { it.isNotBlank() }?.let { s ->
                        runCatching { JSONObject(s) }.getOrNull()?.let {
                            val authorKey = raw.optString("author_id").ifBlank { id }
                            authors[authorKey] = it
                        }
                    }
                    c.getString(3)?.takeIf { it.isNotBlank() }?.let { s ->
                        runCatching { JSONObject(s) }.getOrNull()?.let { states[id] = it }
                    }
                    c.getString(4)?.takeIf { it.isNotBlank() }?.let { s ->
                        runCatching { JSONObject(s) }.getOrNull()?.let { reads[id] = it }
                    }
                    c.getString(5)?.takeIf { it.isNotBlank() }?.let { s ->
                        runCatching {
                            val arr = JSONArray(s)
                            List(arr.length()) { idx -> arr.optJSONObject(idx) }.filterNotNull()
                        }.getOrNull()?.let { previews[id] = it }
                    }
                    c.getString(6)?.takeIf { it.isNotBlank() }?.let { s ->
                        runCatching { JSONObject(s) }.getOrNull()?.let { polls[id] = it }
                    }
                    c.getString(7)?.takeIf { it.isNotBlank() }?.let { s ->
                        runCatching {
                            val arr = JSONArray(s)
                            List(arr.length()) { idx -> arr.optJSONObject(idx) }.filterNotNull()
                        }.getOrNull()?.let { attachments[id] = it }
                    }
                    c.getString(8)?.takeIf { it.isNotBlank() }?.let { s ->
                        runCatching { JSONObject(s) }.getOrNull()?.let { translations[id] = it }
                    }
                }
            }

            if (notices.isEmpty()) return null
            NoticeCachedPayload(
                notices = notices,
                authors = authors,
                states = states,
                reads = reads,
                previews = previews,
                polls = polls,
                attachments = attachments,
                translations = translations,
                hasMore = notices.size >= 20
            )
        }.getOrNull()
    }

    fun upsertAsync(
        context: Context,
        batchId: String,
        notices: List<JSONObject>,
        authors: Map<String, JSONObject>,
        states: Map<String, JSONObject>,
        reads: Map<String, JSONObject>,
        previews: Map<String, List<JSONObject>>,
        polls: Map<String, JSONObject>,
        attachments: Map<String, List<JSONObject>>,
        translations: Map<String, JSONObject>,
        markFullSync: Boolean
    ) {
        if (batchId.isBlank() || notices.isEmpty()) return
        val appCtx = context.applicationContext
        val snapshotNotices = notices.toList()
        val snapshotAuthors = authors.toMap()
        val snapshotStates = states.toMap()
        val snapshotReads = reads.toMap()
        val snapshotPreviews = previews.toMap()
        val snapshotPolls = polls.toMap()
        val snapshotAttachments = attachments.toMap()
        val snapshotTranslations = translations.toMap()
        val nowMs = System.currentTimeMillis()

        storageQueue.execute {
            runCatching {
                val db = helper(appCtx).writableDatabase
                var newestCursor = ""
                db.beginTransaction()
                try {
                    for (n in snapshotNotices) {
                        val id = n.optString("id").takeIf { it.isNotBlank() } ?: continue
                        val pub = n.optString("published_at")
                        val upd = n.optString("updated_at").ifBlank { pub }
                        if (upd > newestCursor) newestCursor = upd
                        val authorId = n.optString("author_id")

                        val cv = ContentValues().apply {
                            put("id", id)
                            put("batch_id", batchId)
                            put("published_at", pub)
                            put("raw_json", n.toString())
                            put("author_json", snapshotAuthors[authorId]?.toString())
                            put("state_json", snapshotStates[id]?.toString())
                            put("read_json", snapshotReads[id]?.toString())
                            put("previews_json", snapshotPreviews[id]?.let { JSONArray(it).toString() })
                            put("poll_json", snapshotPolls[id]?.toString())
                            put("attachments_json", snapshotAttachments[id]?.let { JSONArray(it).toString() })
                            put("translation_json", snapshotTranslations[id]?.toString())
                        }
                        db.insertWithOnConflict(TABLE_NOTICES, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                    }

                    if (newestCursor.isNotBlank()) {
                        val existingMeta = db.rawQuery(
                            "SELECT last_synced_at, last_full_sync_ms FROM $TABLE_META WHERE batch_id = ? LIMIT 1",
                            arrayOf(batchId)
                        ).use { c ->
                            if (c.moveToFirst()) Pair(c.getString(0).orEmpty(), c.getLong(1)) else null
                        }
                        val nextCursor = maxOf(newestCursor, existingMeta?.first.orEmpty())
                        val nextFullMs = if (markFullSync) nowMs else (existingMeta?.second ?: nowMs)
                        val metaCv = ContentValues().apply {
                            put("batch_id", batchId)
                            put("last_synced_at", nextCursor)
                            put("last_full_sync_ms", nextFullMs)
                        }
                        db.insertWithOnConflict(TABLE_META, null, metaCv, SQLiteDatabase.CONFLICT_REPLACE)
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            }
        }
    }
}

package app.dazzit.player.core

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.provider.MediaStore
import java.io.File

/** Worker-thread cache. Never reuse analysis of a source whose revision cannot be checked. */
internal object MixCueCache {
    private class Store(context: Context) : SQLiteOpenHelper(context, "mix-cues.db", null, 2) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("""CREATE TABLE cues (
                source_uri TEXT PRIMARY KEY, last_modified INTEGER NOT NULL,
                duration INTEGER NOT NULL, bpm REAL NOT NULL, rms REAL NOT NULL,
                beat INTEGER NOT NULL, camelot TEXT, intro INTEGER NOT NULL, outro INTEGER NOT NULL)""")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            db.execSQL("DROP TABLE IF EXISTS cues")
            onCreate(db)
        }
    }

    @Volatile private var store: Store? = null
    private fun db(context: Context) = store ?: synchronized(this) {
        store ?: Store(context.applicationContext).also { store = it }
    }

    private fun revision(context: Context, uri: Uri): Long? = when (uri.scheme) {
        "file" -> uri.path?.let { File(it).lastModified() }
        "content" -> context.contentResolver.query(
            uri, arrayOf(MediaStore.MediaColumns.DATE_MODIFIED), null, null, null,
        )?.use { if (it.moveToFirst()) it.getLong(0) else null }
        else -> null
    }?.takeIf { it > 0 }

    fun load(context: Context, uri: Uri, durationMs: Long): TrackMixProfile? = runCatching {
        val stamp = revision(context, uri) ?: return null
        db(context).readableDatabase.rawQuery(
            "SELECT bpm,rms,beat,camelot,intro,outro FROM cues WHERE source_uri=? AND last_modified=? AND duration=?",
            arrayOf(uri.toString(), stamp.toString(), durationMs.toString()),
        ).use {
            if (!it.moveToFirst()) return null
            val key = it.getString(3)?.let { label -> CamelotKey(label.dropLast(1).toInt(), label.last()) }
            TrackMixProfile(it.getFloat(0), key, it.getFloat(1), it.getLong(2), it.getLong(4), it.getLong(5))
        }
    }.getOrNull()

    fun withEdges(context: Context, uri: Uri, profile: TrackMixProfile): TrackMixProfile {
        if (uri.scheme != "content" && uri.scheme != "file") return profile
        val edges = runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use {
                uniffi.dazzit_core.analyzeMixEdges(it.detachFd())
            }
        }.getOrNull() ?: return profile
        return profile.copy(trimStartMs = edges.trimStartMs.toLong(), trimEndMs = edges.trimEndMs.toLong())
    }

    fun save(context: Context, uri: Uri, durationMs: Long, profile: TrackMixProfile) {
        runCatching {
            val stamp = revision(context, uri) ?: return
            val values = ContentValues().apply {
                put("source_uri", uri.toString())
                put("last_modified", stamp)
                put("duration", durationMs)
                put("bpm", profile.bpm)
                put("rms", profile.rmsDb)
                put("intro", profile.trimStartMs)
                put("outro", profile.trimEndMs)
                put("beat", profile.firstBeatOffsetMs)
                put("camelot", profile.key?.label)
            }
            db(context).writableDatabase.insertWithOnConflict("cues", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }
}

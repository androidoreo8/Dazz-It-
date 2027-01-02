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
    private val descriptors = listOf(
        "intro_immediate",
        "intro_silence_verified",
        "intro_attack_sharpness",
        "intro_bass_ratio",
        "outro_bass_ratio",
        "intro_vocal_density",
        "outro_vocal_density",
        "intro_rhythm_density",
        "outro_rhythm_density",
        "intro_brightness",
        "outro_brightness",
        "outro_fade_slope",
        "intro_rms_db",
        "outro_rms_db",
        "intro_sustained",
        "key_confidence",
        "bpm_confidence",
    )

    private class Store(context: Context) : SQLiteOpenHelper(context, "mix-cues.db", null, 3) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("""CREATE TABLE cues (
                source_uri TEXT PRIMARY KEY, last_modified INTEGER NOT NULL,
                duration INTEGER NOT NULL, bpm REAL NOT NULL, rms REAL NOT NULL,
                beat INTEGER NOT NULL, camelot TEXT, intro INTEGER NOT NULL, outro INTEGER NOT NULL)""")
            addDescriptors(db)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 3) addDescriptors(db)
        }

        private fun addDescriptors(db: SQLiteDatabase) {
            val existing = db.rawQuery("PRAGMA table_info(cues)", null).use { cursor ->
                buildSet { while (cursor.moveToNext()) add(cursor.getString(1)) }
            }
            for (name in listOf("intro", "outro")) {
                if (name !in existing) db.execSQL("ALTER TABLE cues ADD COLUMN $name INTEGER NOT NULL DEFAULT 0")
            }
            for (name in descriptors) {
                if (name !in existing) db.execSQL("ALTER TABLE cues ADD COLUMN $name REAL")
            }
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
            "SELECT bpm,rms,beat,camelot,intro,outro,${descriptors.joinToString()} FROM cues WHERE bpm_confidence IS NOT NULL AND source_uri=? AND last_modified=? AND duration=?",
            arrayOf(uri.toString(), stamp.toString(), durationMs.toString()),
        ).use {
            if (!it.moveToFirst()) return null
            // The old lag search returned its first candidate even on silence.
            // Preserve v3 rows with measured tempos, including real 90.9 BPM.
            if (it.getFloat(0) == 90.9f && it.getFloat(22) == 0f) return null
            val key = it.getString(3)?.let { label -> CamelotKey(label.dropLast(1).toInt(), label.last()) }
            TrackMixProfile(it.getFloat(0), key, it.getFloat(1), it.getLong(2), it.getLong(4), it.getLong(5),
                introImmediate = it.getInt(6) != 0,
                introSilenceVerified = it.getInt(7) != 0,
                introAttackSharpness = it.getFloat(8),
                introBassRatio = it.getFloat(9),
                outroBassRatio = it.getFloat(10),
                introVocalDensity = it.getFloat(11),
                outroVocalDensity = it.getFloat(12),
                introRhythmDensity = it.getFloat(13),
                outroRhythmDensity = it.getFloat(14),
                introBrightness = it.getFloat(15),
                outroBrightness = it.getFloat(16),
                outroFadeSlope = it.getFloat(17),
                introRmsDb = it.getFloat(18),
                outroRmsDb = it.getFloat(19),
                introSustained = it.getInt(20) != 0,
                keyConfidence = it.getFloat(21),
                bpmConfidence = it.getFloat(22),
            )
        }
    }.getOrNull()

    fun withEdges(context: Context, uri: Uri, profile: TrackMixProfile): TrackMixProfile {
        if (uri.scheme != "content" && uri.scheme != "file") return profile
        val edges = runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use {
                uniffi.dazzit_core.analyzeMixEdges(it.detachFd())
            }
        }.getOrNull() ?: return profile
        return profile.copy(trimStartMs = edges.trimStartMs.toLong(), trimEndMs = edges.trimEndMs.toLong(),
            introImmediate = edges.introImmediate,
            introSilenceVerified = edges.introSilenceVerified,
            introAttackSharpness = edges.introAttackSharpness,
            introBassRatio = edges.introBassRatio,
            outroBassRatio = edges.outroBassRatio,
            introVocalDensity = edges.introVocalDensity,
            outroVocalDensity = edges.outroVocalDensity,
            introRhythmDensity = edges.introRhythmDensity,
            outroRhythmDensity = edges.outroRhythmDensity,
            introBrightness = edges.introBrightness,
            outroBrightness = edges.outroBrightness,
            outroFadeSlope = edges.outroFadeSlope,
            introRmsDb = edges.introRmsDb,
            outroRmsDb = edges.outroRmsDb,
            introSustained = edges.introSustained,
        )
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
                put("intro_immediate", profile.introImmediate)
                put("intro_silence_verified", profile.introSilenceVerified)
                put("intro_attack_sharpness", profile.introAttackSharpness)
                put("intro_bass_ratio", profile.introBassRatio)
                put("outro_bass_ratio", profile.outroBassRatio)
                put("intro_vocal_density", profile.introVocalDensity)
                put("outro_vocal_density", profile.outroVocalDensity)
                put("intro_rhythm_density", profile.introRhythmDensity)
                put("outro_rhythm_density", profile.outroRhythmDensity)
                put("intro_brightness", profile.introBrightness)
                put("outro_brightness", profile.outroBrightness)
                put("outro_fade_slope", profile.outroFadeSlope)
                put("intro_rms_db", profile.introRmsDb)
                put("outro_rms_db", profile.outroRmsDb)
                put("intro_sustained", profile.introSustained)
                put("key_confidence", profile.keyConfidence)
                put("bpm_confidence", profile.bpmConfidence)
                put("beat", profile.firstBeatOffsetMs)
                put("camelot", profile.key?.label)
            }
            db(context).writableDatabase.insertWithOnConflict("cues", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }
}

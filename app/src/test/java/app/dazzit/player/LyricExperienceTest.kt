package app.dazzit.player

import app.dazzit.player.data.*
import app.dazzit.player.hardware.LyricLine
import app.dazzit.player.ui.components.*
import org.junit.Test

class LyricExperienceTest {
    @Test fun calmPreviewTracksLinesInsteadOfWordFrames() {
        val indices = listOf(0, 35, 70, 100).map { pct ->
            lyricSample.lines.indexOfLast { (it.timeMs ?: Long.MAX_VALUE) <= calmSampleTime(pct * 24L) }
        }
        check(indices == listOf(0, 1, 1, 2))
    }

    @Test fun classicKeepsLineTrackingWithoutSavedWordEffects() {
        for (style in LyricsWindowStyle.entries) {
            check(LyricsWindowStyle.fromStoredName(style.name) == style)
            if (!style.classic) continue
            check(LyricsAnimationStyle.entries.filter { style.accepts(it) } == listOf(LyricsAnimationStyle.VINYL_SCROLL))
            check(style.displayEffect(LyricsAnimationStyle.SHIMMER_SWEEP,
                LyricsBehaviorConfig(wordSweepEnabled = true)) == LyricsAnimationStyle.VINYL_SCROLL)
            check(style.effectForSelection(LyricsAnimationStyle.SPOTLIGHT) == LyricsAnimationStyle.VINYL_SCROLL)
        }
    }

    @Test fun minimalCaptionsReserveOneSupportingLine() {
        for (layout in listOf(MiniLyricLayout.MINIMAL_LEFT, MiniLyricLayout.MINIMAL_CENTERED)) {
            check(layout.minimal && miniSecond(layout, "kōshi", "Panel") == "kōshi")
            check(miniSecond(layout, " ", "Panel") == null)
        }
        check(minimalRows(false, false, 3) == 2)
        check(minimalRows(false, false, 1) == 1)
        check(minimalRows(false, true, 2) == 1)
        check(minimalRows(true, false, 2) == 1)
    }

    @Test fun miniCueUsesDisplayedIndexAcrossBlankMarkersAndBackwardSeek() {
        val lines = listOf("Grid", " ", "Panel", "", "Grid", "").mapIndexed { i, text ->
            LyricLine(i * 1000L, text)
        }
        val index = miniCueIndex(lines, 1)
        check(index == 2 && lines[index].timeMs == 2000L)
        check(miniCueIndex(lines, index + 1) == 4)
        check(listOf(-1, 0, 3, 5, 6, 1).map { miniCueIndex(lines, it) } == listOf(-1, 0, 4, -1, -1, 2))
    }

    @Test fun romanizationOrderKeepsOriginalAndRespectsExplicitTranslation() {
        check(lyricPair("格子", "kōshi", true) == "kōshi" to "格子")
        check(lyricPair("格子", "kōshi", false) == "格子" to "kōshi")
        check(lyricPair("格子", null, true) == "格子" to null)
        check(lyricPair("格子", "kōshi", true, "grid") == "grid" to "kōshi")
    }

    @Test fun cinemaKeepsTimedWordsOnMeasuredPagesAfterSeek() {
        val line = lyricSample.lines[1]
        val cues = lyricCues(line, line.text, 3600L)
        val pages = listOf(0, 8, 15)
        check(listOf(1000L, 1840L, 2680L, 3400L, 1100L).map { subtitlePage(pages, cues, it) } == listOf(0, 1, 2, 2, 0))
        val part = pageCues(cues, 8, 14).single()
        check(part.range == 0..5 && part.startMs == 1800L && part.endMs == 2400L)
        val long = listOf(LyricCue(0..99, 0, 2000))
        check(subtitlePage(listOf(0, 40, 80), long, 1900) == 2)
        check(pageCues(long, 40, 80).single().range == 0..39)
        check(subtitlePage(listOf(0), emptyList(), 111) == 0)
    }

    @Test fun timedFramesAndBackwardSeek() {
        val line = lyricSample.lines[1]
        val cues = lyricCues(line, line.text, 3600L)
        val poster = stagePhrases(line.text, cues).single()
        check(poster.words[poster.key].text == "prism")
        val frames = listOf(0, 35, 70, 100, 35, 35)
        check(frames.map { pct -> poster.words.count { it.startMs <= 1000L + pct * 24 } } == listOf(1, 3, 4, 4, 3, 3))
        check(cues.map { it.startMs } == line.words.map { it.timeMs })
    }

    @Test fun fallbackPreservesScriptAndOrder() {
        for (text in listOf("青い格子", "aoi koushi", "شبكة زرقاء", "unit 42 ".repeat(42))) {
            val cues = lyricCues(LyricLine(0L, text), text, 5000L)
            val words = stagePhrases(text, cues).flatMap { it.words }
            check(words.joinToString("") { it.text } == text.replace(" ", ""))
            check(words.zipWithNext().all { (a, b) -> a.endMs <= b.startMs })
        }
        check(lyricCues(LyricLine(null, "unit"), "unit", null).isEmpty())
    }

    @Test fun savedStageNames() {
        check(LyricsAnimationStyle.fromStoredName("BIG_WORDS") == LyricsAnimationStyle.BIG_WORDS)
        check(LyricsAnimationStyle.fromStoredName("GHOSTLIGHT") == LyricsAnimationStyle.GHOSTLIGHT)
        check(LyricsAnimationStyle.fromStoredName("SPOTLIGHT") == LyricsAnimationStyle.SPOTLIGHT)
        val styles = LyricsAnimationStyle.entries
        check(styles.indexOf(LyricsAnimationStyle.GHOSTLIGHT) == styles.indexOf(LyricsAnimationStyle.BIG_WORDS) + 1)
        check(LyricsAnimationStyle.GHOSTLIGHT.ownsLayout)
    }

    @Test fun interludeDotsAndClockTransitionsFreezeCleanly() {
        check(interludeProgress(0L, 0L, 9000L) == 0f)
        check(interludeProgress(4500L, 0L, 9000L) == 0.5f)
        check(interludeProgress(9000L, 0L, 9000L) == 1f)
        check(interludeProgress(500L, null, 9000L) == 0f)
        check(interludeDotFill(0f, 0) == 0f && interludeDotFill(0f, 1) == 0f && interludeDotFill(0f, 2) == 0f)
        check(interludeDotFill(0.5f, 0) == 1f && interludeDotFill(0.5f, 1) == 0.5f && interludeDotFill(0.5f, 2) == 0f)
        check(interludeDotFill(1f, 0) == 1f && interludeDotFill(1f, 1) == 1f && interludeDotFill(1f, 2) == 1f)
        check(clockTransitionProgress(1000L, 1000L, 360L) == 0f)
        check(clockTransitionProgress(1180L, 1000L, 360L) == 0.5f)
        check(clockTransitionProgress(1500L, 1000L, 360L) == 1f)
        check(clockTransitionProgress(900L, 1000L, 360L) == 0f)
        check(clockTransitionProgress(1000L, null, 360L) == 1f)
        check(BuiltInLyricProviders.DEFAULT_ORDER.indexOf(BuiltInLyricProviders.NETEASE) <
            BuiltInLyricProviders.DEFAULT_ORDER.indexOf(BuiltInLyricProviders.LRCLIB))
        val interludeLines = listOf(
            LyricLine(0L, "♪"),
            LyricLine(5000L, "First line"),
            LyricLine(10000L, "♪"),
        )
        check(showInterludeDots(interludeLines, 0))
        check(!showInterludeDots(interludeLines, 2) && isTrailingInterlude(interludeLines, 2))
    }

    @Test fun duetRequiresTwoExplicitLeads() {
        val a = LyricLine(0L, "grid", singerId = "one")
        val b = a.copy(singerId = "two")
        val extra = a.copy(singerId = "three")
        check(duetPartner(listOf(a, b, extra.copy(backingVocal = true))) == "two")
        check(duetPartner(listOf(a, b, extra)) == null)
        check(duetPartner(listOf(a, b, extra.copy(singerId = null))) == null)
        check(duetPartner(listOf(a, a)) == null)
    }

    @Test fun selectingLayoutCannotLeaveStandaloneStageInFront() {
        for (layout in LyricsWindowStyle.entries) {
            for (old in LyricsAnimationStyle.entries) {
                val resolved = layout.effectForSelection(old)
                check(layout.accepts(resolved) && !resolved.ownsLayout)
            }
        }
    }

    @Test fun miniLayoutsUseDifferentSupportingLines() {
        check(miniSecond(MiniLyricLayout.NEXT, "kōshi", "08") == "08")
        check(miniSecond(MiniLyricLayout.ROMANIZED_STACK, "格子", "08") == "格子")
        check(miniSecond(MiniLyricLayout.FLOATING, "kōshi", "08") == null)
        check(miniSecond(MiniLyricLayout.SPOTLIGHT, "kōshi", "08") == null)
        check(miniSecond(MiniLyricLayout.NEXT, "kōshi", null) == null)
    }

    @Test fun miniCaptionSlotKeepsExitingLineMetadataForEveryLayout() {
        val lines = listOf(
            LyricLine(1000L, "テンポ悪いまま曖昧に"),
            LyricLine(3000L, ""),
            LyricLine(4000L, "続いてくラリーラリー"),
        )
        for (layout in MiniLyricLayout.entries) {
            val exiting = miniCaptionSlot(
                text = lines[0].text,
                reading = "tempo warui mama aimai ni",
                lines = lines,
                cueIndex = 0,
                layout = layout,
                isLoading = false,
                showPreIntro = false,
                isSynced = true,
                isHoldingIntro = false,
            )
            // Advancing the outer cueIndex creates a new slot without mutating the exiting one.
            val entering = miniCaptionSlot(
                text = lines[2].text,
                reading = "tsuzui te ku rarī rarī",
                lines = lines,
                cueIndex = 2,
                layout = layout,
                isLoading = false,
                showPreIntro = false,
                isSynced = true,
                isHoldingIntro = false,
            )
            check(exiting.line == lines[0] && exiting.nextLineTimeMs == 3000L && exiting.isSynced)
            check(entering.line == lines[2] && entering.nextLineTimeMs == null && !entering.showUnsyncedBadge)
            if (layout == MiniLyricLayout.NEXT) {
                check(exiting.nextLine == lines[2] && entering.nextLine == null)
            } else {
                check(exiting.nextLine == null && entering.nextLine == null)
            }
            val prompt = miniCaptionSlot(
                text = "intro",
                reading = null,
                lines = lines,
                cueIndex = -1,
                layout = layout,
                isLoading = false,
                showPreIntro = true,
                isSynced = true,
                isHoldingIntro = false,
            )
            check(prompt.line == null && !prompt.showUnsyncedBadge)
            check(prompt.nextLine == if (layout == MiniLyricLayout.NEXT) lines[0] else null)
        }
    }

    @Test fun localTtmlEntryPointKeepsExplicitVoices() {
        val xml = """<tt><body><div>
            <p begin="0s" ttm:agent="a">Grid</p>
            <p begin="1s" ttm:agent="b">Axis</p>
            <p begin="2s" ttm:agent="c" ttm:role="x-bg">Edge</p>
            </div></body></tt>"""
        val parsed = checkNotNull(app.dazzit.player.hardware.LyricsResolver.parseLyricsText(xml, "fixture"))
        check(duetPartner(parsed.lines) == "b")
        check(parsed.lines.last().backingVocal)
        check(app.dazzit.player.hardware.LyricsResolver.activeLineIndex(parsed, 1500L) == 1)
        check(app.dazzit.player.hardware.LyricsResolver.activeLineIndex(parsed, 0L) == 0)
        check(app.dazzit.player.hardware.LyricsResolver.activeLineIndex(lyricSample, 0L) == 0)
    }

    @Test fun oldFlagsAndMergedBloomResolveWithoutEditingPreferences() {
        val legacy = LyricsBehaviorConfig(wordSweepEnabled = true)
        val scroll = LyricsWindowStyle.APPLE_MUSIC
        check(scroll.displayEffect(LyricsAnimationStyle.VINYL_SCROLL, legacy) == LyricsAnimationStyle.PLAIN_SWEEP)
        check(scroll.displayEffect(LyricsAnimationStyle.RISE_AND_GLOW, legacy) == LyricsAnimationStyle.APPLE_WORD_GLOW)
        check(scroll.displayEffect(LyricsAnimationStyle.SPOTLIGHT, legacy) == LyricsAnimationStyle.SPOTLIGHT)
        check(LyricsWindowStyle.YOUTUBE_MUSIC.displayEffect(LyricsAnimationStyle.WORD_LIFT, legacy) ==
            LyricsAnimationStyle.VINYL_SCROLL)
        check(legacy.wordSweepEnabled && legacy.miniLayout == MiniLyricLayout.ROMANIZED_STACK)
    }
}

package app.dazzit.player.core

import kotlin.math.max

enum class StoryboardLayer {
    Background,
    Fail,
    Pass,
    Foreground,
    Overlay,
    ;

    companion object {
        fun parse(token: String): StoryboardLayer? = when (token.trim()) {
            "Background", "0" -> Background
            "Fail", "1" -> Fail
            "Pass", "2" -> Pass
            "Foreground", "3" -> Foreground
            "Overlay", "4" -> Overlay
            else -> null
        }
    }
}

enum class StoryboardOrigin {
    TopLeft,
    TopCentre,
    TopRight,
    CentreLeft,
    Centre,
    CentreRight,
    BottomLeft,
    BottomCentre,
    BottomRight,
    ;

    companion object {
        fun parse(token: String): StoryboardOrigin = when (token.trim()) {
            "TopLeft", "0" -> TopLeft
            "TopCentre", "TopCenter", "1" -> TopCentre
            "TopRight", "2" -> TopRight
            "CentreLeft", "CenterLeft", "3" -> CentreLeft
            "Centre", "Center", "4" -> Centre
            "CentreRight", "CenterRight", "5" -> CentreRight
            "BottomLeft", "6" -> BottomLeft
            "BottomCentre", "BottomCenter", "7" -> BottomCentre
            "BottomRight", "8" -> BottomRight
            else -> Centre
        }
    }
}

enum class StoryboardLoopType {
    LoopForever,
    LoopOnce,
    ;

    companion object {
        fun parse(token: String?): StoryboardLoopType = when (token?.trim()) {
            "LoopOnce", "1" -> LoopOnce
            else -> LoopForever
        }
    }
}

enum class StoryboardEasing(val id: Int) {
    LINEAR(0),
    OUT(1),
    IN(2),
    IN_QUAD(3),
    OUT_QUAD(4),
    IN_OUT_QUAD(5),
    IN_CUBIC(6),
    OUT_CUBIC(7),
    IN_OUT_CUBIC(8),
    ;

    fun apply(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return when (this) {
            LINEAR -> x
            IN, IN_QUAD -> x * x
            OUT, OUT_QUAD -> 1f - (1f - x) * (1f - x)
            IN_OUT_QUAD -> if (x < 0.5f) {
                2f * x * x
            } else {
                val u = -2f * x + 2f
                1f - (u * u) * 0.5f
            }
            IN_CUBIC -> x * x * x
            OUT_CUBIC -> {
                val u = 1f - x
                1f - u * u * u
            }
            IN_OUT_CUBIC -> if (x < 0.5f) {
                4f * x * x * x
            } else {
                val u = -2f * x + 2f
                1f - (u * u * u) * 0.5f
            }
        }
    }

    companion object {
        private val BY_ID = entries.associateBy { it.id }

        fun fromId(id: Int): StoryboardEasing = BY_ID[id] ?: LINEAR
    }
}

enum class StoryboardParameter {
    FLIP_H,
    FLIP_V,
    ADDITIVE,
    ;

    companion object {
        fun parse(token: String): StoryboardParameter? = when (token.trim()) {
            "H", "h" -> FLIP_H
            "V", "v" -> FLIP_V
            "A", "a" -> ADDITIVE
            else -> null
        }
    }
}

data class StoryboardBackground(
    val filePath: String,
    val xOffset: Float = 0f,
    val yOffset: Float = 0f,
)

data class StoryboardVideo(
    val filePath: String,
    val offsetMs: Long = 0L,
    val xOffset: Float = 0f,
    val yOffset: Float = 0f,
)

data class StoryboardBreak(
    val startTimeMs: Long,
    val endTimeMs: Long,
)

sealed class StoryboardCommand {
    abstract val easing: StoryboardEasing
    abstract val startTimeMs: Long
    abstract val endTimeMs: Long

    data class Fade(
        override val easing: StoryboardEasing,
        override val startTimeMs: Long,
        override val endTimeMs: Long,
        val startOpacity: Float,
        val endOpacity: Float,
    ) : StoryboardCommand()

    data class Move(
        override val easing: StoryboardEasing,
        override val startTimeMs: Long,
        override val endTimeMs: Long,
        val startX: Float,
        val startY: Float,
        val endX: Float,
        val endY: Float,
    ) : StoryboardCommand()

    data class MoveX(
        override val easing: StoryboardEasing,
        override val startTimeMs: Long,
        override val endTimeMs: Long,
        val startX: Float,
        val endX: Float,
    ) : StoryboardCommand()

    data class MoveY(
        override val easing: StoryboardEasing,
        override val startTimeMs: Long,
        override val endTimeMs: Long,
        val startY: Float,
        val endY: Float,
    ) : StoryboardCommand()

    data class Scale(
        override val easing: StoryboardEasing,
        override val startTimeMs: Long,
        override val endTimeMs: Long,
        val startScale: Float,
        val endScale: Float,
    ) : StoryboardCommand()

    data class VectorScale(
        override val easing: StoryboardEasing,
        override val startTimeMs: Long,
        override val endTimeMs: Long,
        val startX: Float,
        val startY: Float,
        val endX: Float,
        val endY: Float,
    ) : StoryboardCommand()

    data class Rotate(
        override val easing: StoryboardEasing,
        override val startTimeMs: Long,
        override val endTimeMs: Long,
        val startRad: Float,
        val endRad: Float,
    ) : StoryboardCommand()

    data class Color(
        override val easing: StoryboardEasing,
        override val startTimeMs: Long,
        override val endTimeMs: Long,
        val startR: Int,
        val startG: Int,
        val startB: Int,
        val endR: Int,
        val endG: Int,
        val endB: Int,
    ) : StoryboardCommand()

    data class Parameter(
        override val easing: StoryboardEasing,
        override val startTimeMs: Long,
        override val endTimeMs: Long,
        val parameter: StoryboardParameter,
    ) : StoryboardCommand()

    internal fun shifted(offsetMs: Long): StoryboardCommand = when (this) {
        is Fade -> copy(startTimeMs = startTimeMs + offsetMs, endTimeMs = endTimeMs + offsetMs)
        is Move -> copy(startTimeMs = startTimeMs + offsetMs, endTimeMs = endTimeMs + offsetMs)
        is MoveX -> copy(startTimeMs = startTimeMs + offsetMs, endTimeMs = endTimeMs + offsetMs)
        is MoveY -> copy(startTimeMs = startTimeMs + offsetMs, endTimeMs = endTimeMs + offsetMs)
        is Scale -> copy(startTimeMs = startTimeMs + offsetMs, endTimeMs = endTimeMs + offsetMs)
        is VectorScale -> copy(startTimeMs = startTimeMs + offsetMs, endTimeMs = endTimeMs + offsetMs)
        is Rotate -> copy(startTimeMs = startTimeMs + offsetMs, endTimeMs = endTimeMs + offsetMs)
        is Color -> copy(startTimeMs = startTimeMs + offsetMs, endTimeMs = endTimeMs + offsetMs)
        is Parameter -> copy(startTimeMs = startTimeMs + offsetMs, endTimeMs = endTimeMs + offsetMs)
    }
}

data class StoryboardTrigger(
    val name: String,
    val startTimeMs: Long?,
    val endTimeMs: Long?,
    val groupNumber: Int = 0,
    val commands: List<StoryboardCommand>,
)

data class EvaluatedStoryboardSprite(
    val layer: StoryboardLayer,
    val origin: StoryboardOrigin,
    val filePath: String,
    val frameIndex: Int,
    val x: Float,
    val y: Float,
    val opacity: Float,
    val scaleX: Float,
    val scaleY: Float,
    val rotation: Float,
    val colorR: Int,
    val colorG: Int,
    val colorB: Int,
    val flipH: Boolean,
    val flipV: Boolean,
    val additive: Boolean,
)

private data class ScalarEvent(
    val startTimeMs: Long,
    val endTimeMs: Long,
    val easing: StoryboardEasing,
    val startValue: Float,
    val endValue: Float,
)

private data class ColorEvent(
    val startTimeMs: Long,
    val endTimeMs: Long,
    val easing: StoryboardEasing,
    val startR: Int,
    val startG: Int,
    val startB: Int,
    val endR: Int,
    val endG: Int,
    val endB: Int,
)

class StoryboardSprite(
    val layer: StoryboardLayer,
    val origin: StoryboardOrigin,
    val filePath: String,
    val initialX: Float,
    val initialY: Float,
    val isAnimation: Boolean = false,
    val frameCount: Int = 1,
    val frameDelayMs: Double = 0.0,
    val loopType: StoryboardLoopType = StoryboardLoopType.LoopForever,
    val commands: List<StoryboardCommand>,
    val triggers: List<StoryboardTrigger> = emptyList(),
) {
    val hasCommands: Boolean = commands.isNotEmpty()
    val startTimeMs: Long = commands.minOfOrNull { it.startTimeMs } ?: 0L
    val endTimeMs: Long = commands.maxOfOrNull { it.endTimeMs } ?: 0L

    private val fadeEvents: List<ScalarEvent>
    private val xEvents: List<ScalarEvent>
    private val yEvents: List<ScalarEvent>
    private val scaleXEvents: List<ScalarEvent>
    private val scaleYEvents: List<ScalarEvent>
    private val rotateEvents: List<ScalarEvent>
    private val colorEvents: List<ColorEvent>
    private val parameterEvents: List<StoryboardCommand.Parameter>

    init {
        val fades = mutableListOf<ScalarEvent>()
        val xs = mutableListOf<ScalarEvent>()
        val ys = mutableListOf<ScalarEvent>()
        val sxs = mutableListOf<ScalarEvent>()
        val sys = mutableListOf<ScalarEvent>()
        val rots = mutableListOf<ScalarEvent>()
        val cols = mutableListOf<ColorEvent>()
        val params = mutableListOf<StoryboardCommand.Parameter>()

        for (cmd in commands) {
            when (cmd) {
                is StoryboardCommand.Fade -> fades.add(
                    ScalarEvent(cmd.startTimeMs, cmd.endTimeMs, cmd.easing, cmd.startOpacity, cmd.endOpacity),
                )
                is StoryboardCommand.Move -> {
                    xs.add(ScalarEvent(cmd.startTimeMs, cmd.endTimeMs, cmd.easing, cmd.startX, cmd.endX))
                    ys.add(ScalarEvent(cmd.startTimeMs, cmd.endTimeMs, cmd.easing, cmd.startY, cmd.endY))
                }
                is StoryboardCommand.MoveX -> xs.add(
                    ScalarEvent(cmd.startTimeMs, cmd.endTimeMs, cmd.easing, cmd.startX, cmd.endX),
                )
                is StoryboardCommand.MoveY -> ys.add(
                    ScalarEvent(cmd.startTimeMs, cmd.endTimeMs, cmd.easing, cmd.startY, cmd.endY),
                )
                is StoryboardCommand.Scale -> {
                    sxs.add(ScalarEvent(cmd.startTimeMs, cmd.endTimeMs, cmd.easing, cmd.startScale, cmd.endScale))
                    sys.add(ScalarEvent(cmd.startTimeMs, cmd.endTimeMs, cmd.easing, cmd.startScale, cmd.endScale))
                }
                is StoryboardCommand.VectorScale -> {
                    sxs.add(ScalarEvent(cmd.startTimeMs, cmd.endTimeMs, cmd.easing, cmd.startX, cmd.endX))
                    sys.add(ScalarEvent(cmd.startTimeMs, cmd.endTimeMs, cmd.easing, cmd.startY, cmd.endY))
                }
                is StoryboardCommand.Rotate -> rots.add(
                    ScalarEvent(cmd.startTimeMs, cmd.endTimeMs, cmd.easing, cmd.startRad, cmd.endRad),
                )
                is StoryboardCommand.Color -> cols.add(
                    ColorEvent(
                        cmd.startTimeMs,
                        cmd.endTimeMs,
                        cmd.easing,
                        cmd.startR,
                        cmd.startG,
                        cmd.startB,
                        cmd.endR,
                        cmd.endG,
                        cmd.endB,
                    ),
                )
                is StoryboardCommand.Parameter -> params.add(cmd)
            }
        }

        // Kotlin's sortedBy is stable, preserving declaration order for equal start times.
        fadeEvents = fades.sortedBy { it.startTimeMs }
        xEvents = xs.sortedBy { it.startTimeMs }
        yEvents = ys.sortedBy { it.startTimeMs }
        scaleXEvents = sxs.sortedBy { it.startTimeMs }
        scaleYEvents = sys.sortedBy { it.startTimeMs }
        rotateEvents = rots.sortedBy { it.startTimeMs }
        colorEvents = cols.sortedBy { it.startTimeMs }
        parameterEvents = params.sortedBy { it.startTimeMs }
    }

    fun evaluate(timeMs: Long): EvaluatedStoryboardSprite? {
        if (!hasCommands || timeMs < startTimeMs || timeMs > endTimeMs) return null

        val opacity = sampleScalar(fadeEvents, timeMs, 1f).coerceIn(0f, 1f)
        if (opacity <= 0f) return null

        val scaleX = sampleScalar(scaleXEvents, timeMs, 1f)
        val scaleY = sampleScalar(scaleYEvents, timeMs, 1f)
        if (scaleX == 0f || scaleY == 0f) return null

        val x = sampleScalar(xEvents, timeMs, initialX)
        val y = sampleScalar(yEvents, timeMs, initialY)
        val rotation = sampleScalar(rotateEvents, timeMs, 0f)
        val (r, g, b) = sampleColor(colorEvents, timeMs)

        var flipH = false
        var flipV = false
        var additive = false
        for (param in parameterEvents) {
            val active = if (param.startTimeMs == param.endTimeMs) {
                timeMs >= param.startTimeMs
            } else {
                timeMs in param.startTimeMs..param.endTimeMs
            }
            if (active) {
                when (param.parameter) {
                    StoryboardParameter.FLIP_H -> flipH = true
                    StoryboardParameter.FLIP_V -> flipV = true
                    StoryboardParameter.ADDITIVE -> additive = true
                }
            }
        }

        val frameIndex = if (isAnimation && frameCount > 1 && frameDelayMs > 0.0) {
            val elapsed = max(0L, timeMs - startTimeMs)
            val rawFrame = (elapsed / frameDelayMs).toLong()
            when (loopType) {
                StoryboardLoopType.LoopForever -> (rawFrame % frameCount.toLong()).toInt()
                StoryboardLoopType.LoopOnce -> rawFrame.coerceAtMost((frameCount - 1).toLong()).toInt()
            }
        } else {
            0
        }

        val resolvedPath = if (isAnimation) resolveFramePath(filePath, frameIndex) else filePath

        return EvaluatedStoryboardSprite(
            layer = layer,
            origin = origin,
            filePath = resolvedPath,
            frameIndex = frameIndex,
            x = x,
            y = y,
            opacity = opacity,
            scaleX = scaleX,
            scaleY = scaleY,
            rotation = rotation,
            colorR = r,
            colorG = g,
            colorB = b,
            flipH = flipH,
            flipV = flipV,
            additive = additive,
        )
    }

    private companion object {
        fun sampleScalar(events: List<ScalarEvent>, timeMs: Long, defaultValue: Float): Float {
            if (events.isEmpty()) return defaultValue
            if (timeMs < events[0].startTimeMs) return events[0].startValue
            var chosen = events[0]
            for (i in 1 until events.size) {
                val ev = events[i]
                if (ev.startTimeMs <= timeMs) {
                    chosen = ev
                } else {
                    break
                }
            }
            return interpolate(chosen.startTimeMs, chosen.endTimeMs, chosen.easing, chosen.startValue, chosen.endValue, timeMs)
        }

        fun sampleColor(events: List<ColorEvent>, timeMs: Long): Triple<Int, Int, Int> {
            if (events.isEmpty()) return Triple(255, 255, 255)
            if (timeMs < events[0].startTimeMs) {
                return Triple(events[0].startR, events[0].startG, events[0].startB)
            }
            var chosen = events[0]
            for (i in 1 until events.size) {
                val ev = events[i]
                if (ev.startTimeMs <= timeMs) {
                    chosen = ev
                } else {
                    break
                }
            }
            val factor = progress(chosen.startTimeMs, chosen.endTimeMs, chosen.easing, timeMs)
            val r = (chosen.startR + (chosen.endR - chosen.startR) * factor).toInt().coerceIn(0, 255)
            val g = (chosen.startG + (chosen.endG - chosen.startG) * factor).toInt().coerceIn(0, 255)
            val b = (chosen.startB + (chosen.endB - chosen.startB) * factor).toInt().coerceIn(0, 255)
            return Triple(r, g, b)
        }

        fun progress(startMs: Long, endMs: Long, easing: StoryboardEasing, timeMs: Long): Float {
            if (timeMs <= startMs || endMs <= startMs) return if (timeMs >= endMs) 1f else 0f
            if (timeMs >= endMs) return 1f
            val raw = (timeMs - startMs).toFloat() / (endMs - startMs).toFloat()
            return easing.apply(raw)
        }

        fun interpolate(
            startMs: Long,
            endMs: Long,
            easing: StoryboardEasing,
            startValue: Float,
            endValue: Float,
            timeMs: Long,
        ): Float {
            val factor = progress(startMs, endMs, easing, timeMs)
            return startValue + (endValue - startValue) * factor
        }

        fun resolveFramePath(basePath: String, frameIndex: Int): String {
            val lastSlash = basePath.lastIndexOf('/')
            val lastDot = basePath.lastIndexOf('.')
            return if (lastDot > lastSlash) {
                basePath.substring(0, lastDot) + frameIndex + basePath.substring(lastDot)
            } else {
                basePath + frameIndex
            }
        }
    }
}

/**
 * Clean-room osu! storyboard parser and evaluator (640x480 coordinate space).
 * Follows the public osu! storyboard (.osu [Events] / .osb) specification.
 */
class OsuStoryboard(
    val background: StoryboardBackground? = null,
    val video: StoryboardVideo? = null,
    val breaks: List<StoryboardBreak> = emptyList(),
    sprites: List<StoryboardSprite> = emptyList(),
    val variables: Map<String, String> = emptyMap(),
) {
    // Stable sort keeps declaration order within each layer (.osu before .osb when merged).
    val sprites: List<StoryboardSprite> = sprites.sortedBy { it.layer.ordinal }

    fun evaluate(timeMs: Long): List<EvaluatedStoryboardSprite> {
        val visible = ArrayList<EvaluatedStoryboardSprite>(sprites.size)
        for (sprite in sprites) {
            val evaluated = sprite.evaluate(timeMs)
            if (evaluated != null) visible.add(evaluated)
        }
        return visible
    }

    companion object {
        const val STAGE_WIDTH: Float = 640f
        const val STAGE_HEIGHT: Float = 480f
        private const val MAX_LOOP_EXPANSION: Int = 10_000

        fun parseOsu(osuText: String): OsuStoryboard = parseSingle(osuText)

        fun parseOsb(osbText: String): OsuStoryboard = parseSingle(osbText)

        fun parse(osuText: String, osbText: String? = null): OsuStoryboard {
            val fromOsu = parseSingle(osuText)
            if (osbText.isNullOrEmpty()) return fromOsu
            val fromOsb = parseSingle(osbText)
            val mergedVars = LinkedHashMap<String, String>(fromOsu.variables.size + fromOsb.variables.size)
            mergedVars.putAll(fromOsu.variables)
            mergedVars.putAll(fromOsb.variables)
            return OsuStoryboard(
                background = fromOsu.background ?: fromOsb.background,
                video = fromOsu.video ?: fromOsb.video,
                breaks = (fromOsu.breaks + fromOsb.breaks).sortedBy { it.startTimeMs },
                sprites = fromOsu.sprites + fromOsb.sprites,
                variables = mergedVars,
            )
        }

        private class SpriteBuilder(
            val layer: StoryboardLayer,
            val origin: StoryboardOrigin,
            val filePath: String,
            val x: Float,
            val y: Float,
            val isAnimation: Boolean = false,
            val frameCount: Int = 1,
            val frameDelayMs: Double = 0.0,
            val loopType: StoryboardLoopType = StoryboardLoopType.LoopForever,
        ) {
            val commands = mutableListOf<StoryboardCommand>()
            val triggers = mutableListOf<StoryboardTrigger>()

            fun build(): StoryboardSprite = StoryboardSprite(
                layer = layer,
                origin = origin,
                filePath = filePath,
                initialX = x,
                initialY = y,
                isAnimation = isAnimation,
                frameCount = frameCount,
                frameDelayMs = frameDelayMs,
                loopType = loopType,
                commands = commands.toList(),
                triggers = triggers.toList(),
            )
        }

        private sealed class ActiveGroup {
            class Loop(val startTimeMs: Long, val loopCount: Int) : ActiveGroup() {
                val commands = mutableListOf<StoryboardCommand>()
            }

            class Trigger(
                val name: String,
                val startTimeMs: Long?,
                val endTimeMs: Long?,
                val groupNumber: Int,
            ) : ActiveGroup() {
                val commands = mutableListOf<StoryboardCommand>()
            }
        }

        private fun parseSingle(rawText: String): OsuStoryboard {
            val text = rawText.removePrefix("\uFEFF")
            val variables = LinkedHashMap<String, String>()
            var orderedVars: List<Pair<String, String>> = emptyList()
            var section = ""

            var background: StoryboardBackground? = null
            var video: StoryboardVideo? = null
            val breaks = mutableListOf<StoryboardBreak>()
            val sprites = mutableListOf<StoryboardSprite>()

            var currentSprite: SpriteBuilder? = null
            var currentGroup: ActiveGroup? = null

            fun flushGroup() {
                val sprite = currentSprite ?: return
                val group = currentGroup ?: return
                when (group) {
                    is ActiveGroup.Loop -> expandLoop(group, sprite.commands)
                    is ActiveGroup.Trigger -> sprite.triggers.add(
                        StoryboardTrigger(
                            name = group.name,
                            startTimeMs = group.startTimeMs,
                            endTimeMs = group.endTimeMs,
                            groupNumber = group.groupNumber,
                            commands = group.commands.toList(),
                        ),
                    )
                }
                currentGroup = null
            }

            fun flushSprite() {
                flushGroup()
                currentSprite?.let { sprites.add(it.build()) }
                currentSprite = null
            }

            for (rawLine in text.lineSequence()) {
                val trimmed = rawLine.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("//")) continue
                if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                    flushSprite()
                    section = trimmed
                    continue
                }

                when (section) {
                    "[Variables]" -> {
                        val eq = trimmed.indexOf('=')
                        if (eq > 0) {
                            val key = trimmed.substring(0, eq).trim()
                            val value = trimmed.substring(eq + 1).trim()
                            if (key.startsWith("$")) {
                                variables[key] = value
                                // Longest-first prevents $a from replacing prefixes of $ab.
                                orderedVars = variables.entries
                                    .sortedByDescending { it.key.length }
                                    .map { it.key to it.value }
                            }
                        }
                    }

                    "[Events]" -> {
                        val depth = countIndentDepth(rawLine)
                        val substituted = if (orderedVars.isEmpty()) rawLine else substituteVariables(rawLine, orderedVars)
                        val content = substituted.substring(minOf(depth, substituted.length)).trim()
                        if (content.isEmpty() || content.startsWith("//")) continue
                        val parts = splitCsvLine(content)
                        if (parts.isEmpty()) continue

                        if (depth == 0) {
                            flushSprite()
                            when (parts[0].trim()) {
                                "0", "Background" -> {
                                    if (parts.size >= 3) {
                                        background = StoryboardBackground(
                                            filePath = cleanPath(parts[2]),
                                            xOffset = parts.getOrNull(3)?.trim()?.toFloatOrNull() ?: 0f,
                                            yOffset = parts.getOrNull(4)?.trim()?.toFloatOrNull() ?: 0f,
                                        )
                                    }
                                }
                                "1", "Video" -> {
                                    if (parts.size >= 3) {
                                        video = StoryboardVideo(
                                            filePath = cleanPath(parts[2]),
                                            offsetMs = parts[1].trim().toLongOrNull() ?: 0L,
                                            xOffset = parts.getOrNull(3)?.trim()?.toFloatOrNull() ?: 0f,
                                            yOffset = parts.getOrNull(4)?.trim()?.toFloatOrNull() ?: 0f,
                                        )
                                    }
                                }
                                "2", "Break" -> {
                                    if (parts.size >= 3) {
                                        val start = parts[1].trim().toLongOrNull()
                                        val end = parts[2].trim().toLongOrNull()
                                        if (start != null && end != null) {
                                            breaks.add(StoryboardBreak(start, end))
                                        }
                                    }
                                }
                                "4", "Sprite" -> {
                                    if (parts.size >= 6) {
                                        val layer = StoryboardLayer.parse(parts[1]) ?: continue
                                        val origin = StoryboardOrigin.parse(parts[2])
                                        val path = cleanPath(parts[3])
                                        val x = parts[4].trim().toFloatOrNull() ?: 0f
                                        val y = parts[5].trim().toFloatOrNull() ?: 0f
                                        currentSprite = SpriteBuilder(layer, origin, path, x, y)
                                    }
                                }
                                "6", "Animation" -> {
                                    if (parts.size >= 8) {
                                        val layer = StoryboardLayer.parse(parts[1]) ?: continue
                                        val origin = StoryboardOrigin.parse(parts[2])
                                        val path = cleanPath(parts[3])
                                        val x = parts[4].trim().toFloatOrNull() ?: 0f
                                        val y = parts[5].trim().toFloatOrNull() ?: 0f
                                        val frameCount = (parts[6].trim().toIntOrNull() ?: 1).coerceAtLeast(1)
                                        val frameDelay = (parts[7].trim().toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
                                        val loopType = StoryboardLoopType.parse(parts.getOrNull(8))
                                        currentSprite = SpriteBuilder(
                                            layer = layer,
                                            origin = origin,
                                            filePath = path,
                                            x = x,
                                            y = y,
                                            isAnimation = true,
                                            frameCount = frameCount,
                                            frameDelayMs = frameDelay,
                                            loopType = loopType,
                                        )
                                    }
                                }
                            }
                        } else if (currentSprite != null) {
                            val op = parts[0].trim()
                            if (depth == 1) {
                                flushGroup()
                                when (op) {
                                    "L" -> if (parts.size >= 3) {
                                        val startMs = parts[1].trim().toLongOrNull() ?: 0L
                                        val count = parts[2].trim().toIntOrNull() ?: 1
                                        currentGroup = ActiveGroup.Loop(startMs, count)
                                    }
                                    "T" -> if (parts.size >= 2) {
                                        currentGroup = ActiveGroup.Trigger(
                                            name = parts[1].trim(),
                                            startTimeMs = parts.getOrNull(2)?.trim()?.toLongOrNull(),
                                            endTimeMs = parts.getOrNull(3)?.trim()?.toLongOrNull(),
                                            groupNumber = parts.getOrNull(4)?.trim()?.toIntOrNull() ?: 0,
                                        )
                                    }
                                    else -> parseCommands(parts, currentSprite!!.commands)
                                }
                            } else {
                                val target = when (val group = currentGroup) {
                                    is ActiveGroup.Loop -> group.commands
                                    is ActiveGroup.Trigger -> group.commands
                                    null -> currentSprite!!.commands
                                }
                                parseCommands(parts, target)
                            }
                        }
                    }
                }
            }

            flushSprite()
            return OsuStoryboard(
                background = background,
                video = video,
                breaks = breaks.sortedBy { it.startTimeMs },
                sprites = sprites,
                variables = variables,
            )
        }

        private fun expandLoop(loop: ActiveGroup.Loop, out: MutableList<StoryboardCommand>) {
            if (loop.commands.isEmpty()) return
            val loopDuration = loop.commands.maxOf { it.endTimeMs }
            val iterations = if (loopDuration <= 0L) {
                1
            } else {
                loop.loopCount.coerceAtLeast(1).coerceAtMost(MAX_LOOP_EXPANSION)
            }
            for (iter in 0 until iterations) {
                val offsetMs = loop.startTimeMs + iter * loopDuration
                for (cmd in loop.commands) {
                    out.add(cmd.shifted(offsetMs))
                }
            }
        }

        private fun parseCommands(parts: List<String>, out: MutableList<StoryboardCommand>) {
            if (parts.size < 5) return
            val op = parts[0].trim()
            val easing = StoryboardEasing.fromId(parts[1].trim().toIntOrNull() ?: 0)
            val startMs = parts[2].trim().toLongOrNull() ?: return
            val endToken = parts[3].trim()
            val endMs = if (endToken.isEmpty()) startMs else endToken.toLongOrNull() ?: startMs
            val stepMs = endMs - startMs
            val rawParams = parts.subList(4, parts.size)

            when (op) {
                "P" -> {
                    val param = StoryboardParameter.parse(rawParams[0]) ?: return
                    out.add(StoryboardCommand.Parameter(easing, startMs, endMs, param))
                }
                "F", "MX", "MY", "S", "R" -> {
                    val values = rawParams.mapNotNull { it.trim().toFloatOrNull() }
                    emitTupleSegments(values, tupleSize = 1, startMs, stepMs) { s, e, from, to ->
                        val a = from[0]
                        val b = to[0]
                        out.add(
                            when (op) {
                                "F" -> StoryboardCommand.Fade(easing, s, e, a, b)
                                "MX" -> StoryboardCommand.MoveX(easing, s, e, a, b)
                                "MY" -> StoryboardCommand.MoveY(easing, s, e, a, b)
                                "S" -> StoryboardCommand.Scale(easing, s, e, a, b)
                                else -> StoryboardCommand.Rotate(easing, s, e, a, b)
                            },
                        )
                    }
                }
                "M", "V" -> {
                    val values = rawParams.mapNotNull { it.trim().toFloatOrNull() }
                    emitTupleSegments(values, tupleSize = 2, startMs, stepMs) { s, e, from, to ->
                        out.add(
                            if (op == "M") {
                                StoryboardCommand.Move(easing, s, e, from[0], from[1], to[0], to[1])
                            } else {
                                StoryboardCommand.VectorScale(easing, s, e, from[0], from[1], to[0], to[1])
                            },
                        )
                    }
                }
                "C" -> {
                    val values = rawParams.mapNotNull { it.trim().toFloatOrNull() }
                    emitTupleSegments(values, tupleSize = 3, startMs, stepMs) { s, e, from, to ->
                        out.add(
                            StoryboardCommand.Color(
                                easing = easing,
                                startTimeMs = s,
                                endTimeMs = e,
                                startR = from[0].toInt().coerceIn(0, 255),
                                startG = from[1].toInt().coerceIn(0, 255),
                                startB = from[2].toInt().coerceIn(0, 255),
                                endR = to[0].toInt().coerceIn(0, 255),
                                endG = to[1].toInt().coerceIn(0, 255),
                                endB = to[2].toInt().coerceIn(0, 255),
                            ),
                        )
                    }
                }
            }
        }

        private fun emitTupleSegments(
            values: List<Float>,
            tupleSize: Int,
            startMs: Long,
            stepMs: Long,
            emit: (segStartMs: Long, segEndMs: Long, from: FloatArray, to: FloatArray) -> Unit,
        ) {
            val count = values.size / tupleSize
            if (count == 0) return
            if (count == 1) {
                val single = FloatArray(tupleSize) { values[it] }
                emit(startMs, startMs + stepMs, single, single)
                return
            }
            for (seg in 0 until count - 1) {
                val segStart = startMs + seg * stepMs
                val segEnd = segStart + stepMs
                val from = FloatArray(tupleSize) { values[seg * tupleSize + it] }
                val to = FloatArray(tupleSize) { values[(seg + 1) * tupleSize + it] }
                emit(segStart, segEnd, from, to)
            }
        }

        private fun countIndentDepth(line: String): Int {
            var depth = 0
            while (depth < line.length && (line[depth] == ' ' || line[depth] == '_' || line[depth] == '\t')) {
                depth++
            }
            return depth
        }

        private fun substituteVariables(line: String, orderedVars: List<Pair<String, String>>): String {
            if (!line.contains('$')) return line
            var result = line
            for ((key, value) in orderedVars) {
                if (result.contains(key)) {
                    result = result.replace(key, value)
                }
            }
            return result
        }

        private fun cleanPath(raw: String): String {
            val trimmed = raw.trim()
            val unquoted = if (trimmed.length >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
                trimmed.substring(1, trimmed.length - 1)
            } else {
                trimmed
            }
            return unquoted.replace('\\', '/')
        }

        private fun splitCsvLine(line: String): List<String> {
            val parts = mutableListOf<String>()
            val current = StringBuilder()
            var inQuotes = false
            for (ch in line) {
                when {
                    ch == '"' -> {
                        inQuotes = !inQuotes
                        current.append(ch)
                    }
                    ch == ',' && !inQuotes -> {
                        parts.add(current.toString())
                        current.setLength(0)
                    }
                    else -> current.append(ch)
                }
            }
            parts.add(current.toString())
            return parts
        }
    }
}

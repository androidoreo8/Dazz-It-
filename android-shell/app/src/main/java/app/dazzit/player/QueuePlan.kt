package app.dazzit.player

import kotlin.random.Random

internal enum class RepeatMode { OFF, ONE, ALL }

/** Immutable snapshot of the order the user selected, independent of subsequent library changes. */
internal data class QueuePlan<T>(val order:List<T>, val start:Int) {
    init { require(start in order.indices) }

    fun window(single:Boolean):List<T> =
        order.subList(start,minOf(order.size,start+if(single) 1 else 32))

    fun after(completed:Int,repeat:RepeatMode):Int? {
        if(completed !in 1..minOf(32,order.size-start)) return null
        val next=start+completed
        return when {
            repeat==RepeatMode.ONE -> next-1
            next<order.size -> next
            repeat==RepeatMode.ALL -> 0
            else -> null
        }
    }

    fun shuffled(random:Random=Random.Default):QueuePlan<T> {
        val rest=order.toMutableList()
        val selected=rest.removeAt(start)
        rest.shuffle(random)
        rest.add(0,selected)
        return QueuePlan(rest,0)
    }
}
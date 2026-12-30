package app.dazzit.player.hardware

/** Main-thread single flight. A late reply must never execute the next device's action. */
internal class UsbPermissionSlot<T : Any> {
    private var pending: T? = null
    private var device = -1
    private var sequence = 0
    val busy get() = pending != null

    fun begin(id: Int, action: T): Int {
        check(!busy)
        device = id
        pending = action
        return ++sequence
    }

    fun finish(token: Int, id: Int?): T? {
        if (token != sequence || (id != null && id != device)) return null
        return pending.also { pending = null }
    }

    fun detach(id: Int) {
        if (id == device) pending = null
    }
}

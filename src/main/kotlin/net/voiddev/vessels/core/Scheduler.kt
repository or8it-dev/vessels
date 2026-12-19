package net.voiddev.vessels.core

/** Tiny server-thread scheduler. One list, ticked once per server tick; no per-player repeating tasks. */
object Scheduler {
    private class Task(var delay: Int, val action: () -> Unit)

    private val tasks = ArrayList<Task>()
    private val incoming = ArrayList<Task>()
    private var running = false

    fun runLater(ticks: Int, action: () -> Unit) {
        val t = Task(maxOf(0, ticks), action)
        if (running) incoming.add(t) else tasks.add(t)
    }

    fun tick() {
        running = true
        var i = 0
        while (i < tasks.size) {
            val t = tasks[i]
            if (t.delay-- <= 0) {
                tasks[i] = tasks[tasks.size - 1]
                tasks.removeAt(tasks.size - 1)
                try {
                    t.action()
                } catch (e: Exception) {
                    net.voiddev.vessels.Vessels.LOGGER.error("Scheduled vessel task failed", e)
                }
            } else {
                i++
            }
        }
        running = false
        if (incoming.isNotEmpty()) {
            tasks.addAll(incoming)
            incoming.clear()
        }
    }

    fun clear() {
        tasks.clear()
        incoming.clear()
    }
}

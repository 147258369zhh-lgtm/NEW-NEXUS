package io.github.mangi.nexo.agent.virtualdisplay

import android.app.TaskInfo
import android.view.Display
import java.lang.reflect.InvocationTargetException

internal enum class VirtualDisplayMoveResult { MOVED, UNAVAILABLE, UNCONFIRMED }

/** A relaunch is never proof of a move. Use the same exact task identity on both backends. */
internal object VirtualDisplayTaskMove {
    data class Result(val result: VirtualDisplayMoveResult, val taskId: Int = -1)
    internal data class Task(val id: Int, val displayId: Int, val packageName: String)

    internal fun find(tasks: List<Task>, displayId: Int, packageName: String): Task? =
        tasks.singleOrNull { displayId > 0 && packageName.isNotBlank() && it.id > 0 &&
            it.displayId == displayId && it.packageName == packageName }

    internal fun verified(task: Task, after: List<Task>): Boolean = after.any {
        it.id == task.id && it.displayId == Display.DEFAULT_DISPLAY && it.packageName == task.packageName
    }

    fun move(displayId: Int, packageName: String): Result {
        val unavailable = Result(VirtualDisplayMoveResult.UNAVAILABLE)
        val unconfirmed = Result(VirtualDisplayMoveResult.UNCONFIRMED)
        val service = runCatching { Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null) }
            .getOrNull() ?: return unavailable
        val methods = service.javaClass.methods
        val getTasks = listOf(4, 3, 1).firstNotNullOfOrNull { count ->
            methods.firstOrNull { it.name == "getTasks" && it.parameterCount == count }
        } ?: return unavailable
        val display = runCatching { TaskInfo::class.java.getField("displayId") }.getOrNull() ?: return unavailable
        fun read(): List<Task> {
            val tasks = when (getTasks.parameterCount) {
                4 -> getTasks.invoke(service, 50, false, false, Display.INVALID_DISPLAY)
                3 -> getTasks.invoke(service, 50, false, false)
                else -> getTasks.invoke(service, 50)
            } as? List<*> ?: return emptyList()
            return tasks.filterIsInstance<TaskInfo>().map { info ->
                Task(info.taskId, display.getInt(info), (info.topActivity ?: info.baseActivity)?.packageName.orEmpty())
            }
        }
        val target = runCatching { find(read(), displayId, packageName) }.getOrNull() ?: return unavailable
        val method = methods.firstOrNull { it.name == "moveRootTaskToDisplay" && it.parameterCount == 2 } ?: return unavailable
        try { method.invoke(service, target.id, Display.DEFAULT_DISPLAY) }
        catch (e: InvocationTargetException) {
            return if (e.cause is SecurityException) unavailable else unconfirmed
        } catch (_: ReflectiveOperationException) { return unavailable }
        if (!runCatching { verified(target, read()) }.getOrDefault(false)) return unconfirmed
        runCatching { methods.firstOrNull { it.name == "setFocusedRootTask" && it.parameterCount == 1 }?.invoke(service, target.id) }
        return Result(VirtualDisplayMoveResult.MOVED, target.id)
    }
}

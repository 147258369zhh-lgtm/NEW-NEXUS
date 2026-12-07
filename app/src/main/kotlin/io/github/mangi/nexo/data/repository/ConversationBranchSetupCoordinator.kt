package io.github.mangi.nexo.data.repository

import android.content.Context
import androidx.room.withTransaction
import io.github.mangi.nexo.data.db.ConversationBranchSetupEntity
import io.github.mangi.nexo.data.db.NexoDatabase
import io.github.mangi.nexo.fork.conversations.ConversationExtensionDatabase
import io.github.mangi.nexo.fork.conversations.ConversationExtensionRepository
import io.github.mangi.nexo.fork.projects.ProjectRepository
import io.github.mangi.nexo.fork.projects.ProjectSubjectType
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 核心事务固定配置快照，各阶段按 scope 独立提交回执；崩溃/取消后补做剩余阶段，不重置已生效设置。 */
internal object ConversationBranchSetupCoordinator {
    private val mutex = Mutex()

    suspend fun capture(context: Context, sourceId: String, childId: String, now: Long): ConversationBranchSetupEntity = withContext(Dispatchers.IO) {
        val extension = ConversationExtensionDatabase.get(context).conversationExtensionDao().extension(sourceId)
        val project = ProjectRepository.bindingForSubject(context, ProjectSubjectType.CONVERSATION, sourceId)
        ConversationBranchSetupEntity(
            childId, UUID.randomUUID().toString(), extension?.folderId,
            extension?.contextWindowOverride, project?.projectId, now,
        )
    }

    suspend fun ensure(context: Context, id: String, useCurrent: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            var db: NexoDatabase? = null
            var setup: ConversationBranchSetupEntity? = null
            var stage = "SETUP_STORAGE_UNAVAILABLE"
            try {
                val database = NexoDatabase.get(context)
                db = database
                val dao = database.conversationDao()
                val row = dao.branchSetup(id) ?: return@withLock true
                setup = row
                if (row.completedAt != null) return@withLock true
                // 在 mutex 串行保护下依次提交扩展初始化、项目初始化与完成确认，避免完成确认触发器失败回滚已落盘回执。
                stage = "FOLDER_UNAVAILABLE"
                ConversationExtensionRepository.initializeBranch(context, row, useCurrent)
                stage = "PROJECT_UNAVAILABLE"
                ProjectRepository.initializeBranch(context, row, useCurrent)
                stage = "SETUP_STORAGE_UNAVAILABLE"
                currentCoroutineContext().ensureActive()
                database.withTransaction {
                    val latest = dao.branchSetup(id) ?: return@withTransaction
                    if (latest.setupId != row.setupId || latest.completedAt != null) return@withTransaction
                    dao.completeBranchSetup(
                        id,
                        row.setupId,
                        maxOf(System.currentTimeMillis(), row.createdAt),
                        if (useCurrent) "current_settings" else "inherited",
                    )
                }
                true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // 不把 SQL/路径/服务异常正文写进持久记录，只保存稳定且可翻译的阶段码。
                setup?.let { row ->
                    withContext(NonCancellable) {
                        runCatching { db?.conversationDao()?.branchSetupError(id, row.setupId, stage) }
                    }
                }
                false
            }
        }
    }

    suspend fun recoverPending(context: Context) = withContext(Dispatchers.IO) {
        // 每次启动仅尝试一次各条记录；失败留给可见重试或执行前检查，不无限后台循环。
        val ids = mutableListOf<String>()
        val dao = NexoDatabase.get(context).conversationDao()
        var offset = 0
        while (true) {
            val rows = dao.branchSetupsPage(128, offset)
            ids += rows.filter { it.completedAt == null }.map { it.conversationId }
            if (rows.size < 128) break
            offset += rows.size
        }
        for (id in ids) {
            currentCoroutineContext().ensureActive()
            ensure(context, id)
        }
    }

    suspend fun cleanDeleted(context: Context, id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val database = NexoDatabase.get(context)
            database.withTransaction {
                if (database.conversationDao().conversationExists(id)) return@withTransaction
                val extDao = database.conversationExtensionDao()
                extDao.deleteArchiveEvents(id)
                extDao.deleteExtension(id)
                extDao.deleteBranchSetupReceipts(id)
                database.projectDao().deleteBinding(ProjectSubjectType.CONVERSATION, id)
            }
        }
    }
}

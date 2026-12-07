package io.github.mangi.nexo.data.db

import androidx.room.*
import kotlinx.serialization.Serializable

/** 与分支一起提交的配置快照；按 scope 记录回执使重试不会覆盖用户后续修改。 */
@Serializable
@Entity(
    tableName = "conversation_branch_setups",
    foreignKeys = [
        ForeignKey(
            entity = ConversationBranchEntity::class,
            parentColumns = ["conversation_id"],
            childColumns = ["conversation_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["setup_id"], unique = true),
        Index(value = ["completed_at", "created_at"]),
    ],
)
internal data class ConversationBranchSetupEntity(
    @PrimaryKey @ColumnInfo(name = "conversation_id") val conversationId: String,
    @ColumnInfo(name = "setup_id") val setupId: String,
    @ColumnInfo(name = "folder_id") val folderId: String? = null,
    @ColumnInfo(name = "context_window") val contextWindow: Int? = null,
    @ColumnInfo(name = "project_id") val projectId: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "completed_at") val completedAt: Long? = null,
    @ColumnInfo(name = "completion_mode") val completionMode: String? = null,
    @ColumnInfo(name = "error_code") val errorCode: String? = null,
)

/** 按 (setup_id, scope) 记录分支初始化回执，scope 取值为 extension 或 project。 */
@Entity(
    tableName = "branch_setup_receipts",
    primaryKeys = ["setup_id", "scope"],
    indices = [Index("conversation_id")],
)
internal data class BranchSetupReceiptEntity(
    @ColumnInfo(name = "setup_id") val setupId: String,
    @ColumnInfo(name = "scope") val scope: String,
    @ColumnInfo(name = "conversation_id") val conversationId: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
) {
    companion object {
        const val SCOPE_EXTENSION: String = "extension"
        const val SCOPE_PROJECT: String = "project"
    }
}

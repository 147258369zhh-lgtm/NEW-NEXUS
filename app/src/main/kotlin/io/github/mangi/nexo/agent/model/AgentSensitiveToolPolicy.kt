package io.github.mangi.nexo.agent.model

/** 标记原始参数或结果不得进入持久会话的工具。 */
internal object AgentSensitiveToolPolicy {
    fun isSensitive(toolName: String): Boolean =
        toolName.startsWith("mcp_") || toolName in sensitiveTools ||
            toolName in io.github.mangi.nexo.agent.context.PersonalSearchTools.names || toolName in personalPhoneTools

    fun isSensitive(toolName: String, argumentsJson: String): Boolean =
        isSensitive(toolName) || toolName == "get_current_context" &&
            runCatching { org.json.JSONObject(argumentsJson).optBoolean("include_location") }.getOrDefault(false)

    private val personalPhoneTools = AgentPhoneToolCatalog.entries
        .filter { it.personal }
        .mapTo(linkedSetOf()) { it.name }

    private val sensitiveTools = setOf(
        "download_media",
        "get_setting",
        "wifi_credentials",
        "recent_notifications",
        "search_notification_history",
        "recent_app_activity",
        "app_usage_summary",
        "get_current_location",
        "get_device_environment",
        "list_alarms",
        "list_active_timers",
        "search_clipboard_history",
        "get_health_summary",
        "read_sms_code",
        "get_logcat",
        "search_media",
        "search_audio",
        "search_recordings",
        "search_files",
        "search_calendar_events",
        "search_contacts",
        "search_call_history",
        "search_messages",
        "search_downloads",
        "search_coloros_notes",
        "search_notes",
        "search_coloros_recordings",
        "search_recording_summaries",
        "search_coloros_memories",
        "search_system_memories",
        "search_saved_places",
        "search_personal_orders",
        "search_qq_chat_images",
        "search_wechat_chat_images",
        "read_image",
        "set_setting",
        "memory_get",
        "memory_write",
        "voice_synthesize",
        "cloud_document",
        "cloud_media",
        "character_memory_get",
        "character_memory_write",
    )
}

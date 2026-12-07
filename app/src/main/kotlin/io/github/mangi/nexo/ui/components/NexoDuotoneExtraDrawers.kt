package io.github.mangi.nexo.ui.components

/**
 * Semantic archetype classifier for Compose Material Rounded icon names.
 * Preserved for icon analytics, semantic grouping, and classification tests.
 */
internal enum class DuotoneArchetype {
    DEVICE_PHONE,
    PALETTE_THEME,
    SUN_BRIGHTNESS,
    MOON_DARK,
    SPEAKER_SOUND,
    BELL_NOTIFICATION,
    LOCK_SECURITY,
    SHIELD_PRIVACY,
    GRID_APPS,
    BAR_CHART_METRICS,
    WIFI_SIGNAL,
    GLOBE_NETWORK,
    ORBIT_INTERCONNECT,
    ARROWS_TRANSFER,
    LAYERS_MEMORY,
    PERSON_WELLBEING,
    SPARKLE_LEARNING,
    CLOCK_SCHEDULE,
    BOLT_AUTOMATION,
    DOCUMENT_SKILL,
    TERMINAL_CODE,
    CHIP_MODEL,
    SEARCH_ANALYTICS,
    WARNING_SOS,
    SLIDERS_SETTINGS,
    CLOUD_BACKUP,
    FOLDER_PROJECT,
    CHAT_MESSAGE,
    INFO_CIRCLE,
    CHECK_BADGE,
    SYSTEM_UPDATE,
    BUG_DIAGNOSTICS,
    HEART_FAVORITE,
    POWER_CONTROL,
    HEADSET_ASSISTANT,
    TEXT_TYPOGRAPHY,
    IMAGE_MEDIA,
    PAPERCLIP_ATTACH,
    GESTURE_SWIPE,
}

internal fun normalizeDuotoneIconName(rawName: String): String =
    rawName.substringAfterLast('.').lowercase().replace("_", "").replace("-", "")

internal fun classifyIconArchetype(rawName: String): DuotoneArchetype {
    val name = normalizeDuotoneIconName(rawName)
    return when {
        "bugreport" in name || "feedback" in name -> DuotoneArchetype.BUG_DIAGNOSTICS
        "systemupdate" in name || "clouddownload" in name || "filedownload" in name ||
            "download" in name || "uploadfile" in name || "upload" in name -> DuotoneArchetype.SYSTEM_UPDATE
        "powersettingsnew" in name || name == "power" -> DuotoneArchetype.POWER_CONTROL
        "checkcircle" in name || "factcheck" in name || "addtask" in name ||
            "checklist" in name || "checkbox" in name || name == "check" -> DuotoneArchetype.CHECK_BADGE
        name == "info" || name.endsWith("info") || name.startsWith("info") -> DuotoneArchetype.INFO_CIRCLE
        "favorite" in name -> DuotoneArchetype.HEART_FAVORITE
        "supportagent" in name || "assistant" in name || "headset" in name ||
            "hearing" in name || "settingsvoice" in name -> DuotoneArchetype.HEADSET_ASSISTANT
        "textfields" in name || "textformat" in name || "formatbold" in name ||
            "editnote" in name || "stickynote" in name || "shorttext" in name ||
            "notes" in name || name == "title" || name == "edit" -> DuotoneArchetype.TEXT_TYPOGRAPHY
        "image" in name || "photocamera" in name || "screenshotmonitor" in name -> DuotoneArchetype.IMAGE_MEDIA
        "attachfile" in name -> DuotoneArchetype.PAPERCLIP_ATTACH
        "swipe" in name || "gesture" in name || "touchapp" in name ||
            "pantool" in name || "adsclick" in name || "openwith" in name || "vibration" in name -> DuotoneArchetype.GESTURE_SWIPE
        "palette" in name || "color" in name || "brush" in name ||
            "style" in name || "wallpaper" in name || "formatpaint" in name -> DuotoneArchetype.PALETTE_THEME
        "smartphone" in name || "phoneandroid" in name || "phone" in name || "mobile" in name -> DuotoneArchetype.DEVICE_PHONE
        "dashboard" in name || "barchart" in name || "analytics" in name || "insights" in name ||
            "trend" in name || "chart" in name || "assess" in name || "stats" in name ||
            "monitorheart" in name || "datausage" in name || "payments" in name ||
            "accountbalancewallet" in name -> DuotoneArchetype.BAR_CHART_METRICS
        "apps" in name || "grid" in name || "widget" in name || "extension" in name ||
            "inventory" in name || "module" in name || "category" in name || "puzzle" in name -> DuotoneArchetype.GRID_APPS
        "lightmode" in name || "sunny" in name || "brightness" in name -> DuotoneArchetype.SUN_BRIGHTNESS
        "darkmode" in name || "bedtime" in name || "night" in name -> DuotoneArchetype.MOON_DARK
        "volume" in name || "speaker" in name || "mic" in name || "recordvoice" in name ||
            "graphiceq" in name || "audio" in name || "voice" in name || "musicnote" in name -> DuotoneArchetype.SPEAKER_SOUND
        "notif" in name || "alarm" in name || "campaign" in name || "ring" in name -> DuotoneArchetype.BELL_NOTIFICATION
        "lock" in name || "key" in name || "password" in name || "fingerprint" in name || "vpn" in name -> DuotoneArchetype.LOCK_SECURITY
        "security" in name || "shield" in name || "verified" in name || "policy" in name ||
            "gpp" in name || "privacy" in name || "admin" in name -> DuotoneArchetype.SHIELD_PRIVACY
        "wifi" in name || "signal" in name || "rss" in name || "podcast" in name || "bluetooth" in name -> DuotoneArchetype.WIFI_SIGNAL
        "language" in name || "public" in name || "globe" in name || "travel" in name ||
            "translate" in name || "web" in name || "explore" in name || "openinbrowser" in name -> DuotoneArchetype.GLOBE_NETWORK
        "hub" in name || "accounttree" in name || "callsplit" in name || "share" in name ||
            "mediation" in name || "lan" in name || "webhook" in name || "cable" in name ||
            "link" in name || name == "api" -> DuotoneArchetype.ORBIT_INTERCONNECT
        "swap" in name || "sync" in name || "cached" in name || "import" in name ||
            "export" in name || "compare" in name || "refresh" in name || "autorenew" in name ||
            "loop" in name || "restart" in name || "replay" in name || "unfold" in name ||
            "restore" in name -> DuotoneArchetype.ARROWS_TRANSFER
        "layer" in name || "storage" in name || "dns" in name || "database" in name ||
            "library" in name || "book" in name || "collection" in name || "autostories" in name -> DuotoneArchetype.LAYERS_MEMORY
        "person" in name || "accountcircle" in name || "face" in name || "badge" in name ||
            "contact" in name || "health" in name || "selfimprovement" in name ||
            "group" in name || "accessibility" in name -> DuotoneArchetype.PERSON_WELLBEING
        "awesome" in name || "psychology" in name || "lightbulb" in name || "star" in name ||
            "flare" in name || "magic" in name || "science" in name || "school" in name || "tips" in name -> DuotoneArchetype.SPARKLE_LEARNING
        "schedule" in name || "history" in name || "timer" in name || "time" in name ||
            "today" in name || "event" in name || "calendar" in name || "date" in name ||
            "hourglass" in name || "pendingactions" in name -> DuotoneArchetype.CLOCK_SCHEDULE
        "bolt" in name || "flash" in name || "electric" in name || "play" in name ||
            "speed" in name || "rocket" in name || "pause" in name -> DuotoneArchetype.BOLT_AUTOMATION
        "terminal" in name || "code" in name || "dataobject" in name || "bug" in name ||
            "developer" in name || "integration" in name || "keyboard" in name -> DuotoneArchetype.TERMINAL_CODE
        "smarttoy" in name || "memory" in name || "board" in name || "computer" in name ||
            "device" in name || "hardware" in name || "token" in name || "cpu" in name ||
            "battery" in name || "android" in name -> DuotoneArchetype.CHIP_MODEL
        "search" in name || "findreplace" in name || "zoom" in name || "visibility" in name || "scanner" in name -> DuotoneArchetype.SEARCH_ANALYTICS
        "warn" in name || "error" in name || "report" in name || "delete" in name ||
            "block" in name || "cancel" in name || "danger" in name || "sos" in name || name == "stop" -> DuotoneArchetype.WARNING_SOS
        "cloud" in name || "backup" in name -> DuotoneArchetype.CLOUD_BACKUP
        "folder" in name || "archive" in name || "work" in name || "project" in name ||
            "source" in name || "shoppingbag" in name || "drivefilemove" in name -> DuotoneArchetype.FOLDER_PROJECT
        "chat" in name || "forum" in name || "message" in name || "sms" in name ||
            "comment" in name || "mail" in name || name == "send" -> DuotoneArchetype.CHAT_MESSAGE
        "setting" in name || "tune" in name || "build" in name || "engineer" in name ||
            "handyman" in name || "construction" in name || "filteralt" in name || "sort" in name -> DuotoneArchetype.SLIDERS_SETTINGS
        else -> DuotoneArchetype.DOCUMENT_SKILL
    }
}

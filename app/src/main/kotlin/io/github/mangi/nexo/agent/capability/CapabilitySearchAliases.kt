package io.github.mangi.nexo.agent.capability

/** Retrieval vocabulary for existing candidates. Source tags describe routes, never readiness. */
internal object CapabilitySearchAliases {
    private val purposes = mapOf(
        "terminal" to "shell bash python node npm pip uv git pdf ffmpeg pandoc tex 编程 脚本 终端 命令 文档转换 视频转码 视频压缩 音频提取 安装依赖",
        "terminal_job" to "shell python node 后台任务 长任务 后台脚本 任务日志",
        "terminal_daemon" to "web server 后台服务 常驻进程 守护进程",
        "skills_list" to "skills 技能库 列出技能 查找技能",
        "skills_read" to "skills 阅读技能 使用说明 指令",
        "skills_read_resource" to "skills 技能资源 参考资料",
        "web_search" to "web search 联网搜索 网页检索 网上查资料",
        "fetch_url" to "web fetch 网页抓取 打开链接 读取网址",
        "read_file" to "files 读取文件 查看文本",
        "write_file" to "files 写入文件 保存文本",
        "glob_files" to "files find 按文件名查找 路径匹配",
        "grep_files" to "files search 搜索文件内容 全文检索 查找代码",
        "cloud_document" to "ocr embedding rerank 扫描件识字 文字识别 解析文档 提取表格 翻译 向量",
        "cloud_media" to "image video 文生图 生成图片 绘图 生成视频 媒体",
        "connector_call" to "connector api rest graphql websocket 调用接口 连接服务",
        "input_text" to "输入英文 追加文本 输入数字",
        "type_text" to "输入文本 输入中文 微信发消息 打字 输入框 发送",
        "observe_screen" to "查看屏幕 观察界面 截屏 截图 虚拟屏 UI树",
        "launch_app" to "打开应用 启动微信 虚拟屏 运行app 打开软件",
        "search_apps" to "搜索应用 查找软件 包名",
        "tap_element" to "点击元素 点击控件 按钮 发送",
        "tap" to "点击屏幕 坐标点击",
        "tap_area" to "点击区域 区域点击",
        "press_key" to "按键 返回 回车 发送 paste",
        "scroll" to "滑动 滚动 翻页",
        "scroll_element" to "滚动元素 列表滑动",
        "present_to_user" to "呈现主屏 切回主屏 虚拟屏展示",
        "release_gui" to "释放屏幕 结束控制 退出虚拟屏",
        "wait_for_text" to "等待文本 页面加载",
        "wait_for_package" to "等待应用 切换完成",
        "plugin" to "安装插件 停用插件 管理插件",
    )

    fun purpose(id: String): String = purposes[id].orEmpty()

    private val taskWords = mapOf(
        "video" to "视频", "videos" to "视频", "audio" to "音频",
        "compress" to "压缩", "compression" to "压缩", "transcode" to "转码",
        "spreadsheet" to "表格", "spreadsheets" to "表格", "workbook" to "工作簿 表格",
        "worksheet" to "工作表 表格", "sort" to "排序", "sorts" to "排序", "sorting" to "排序",
        "column" to "按列", "columns" to "按列", "deduplicate" to "去重", "dedup" to "去重",
    )
    private val englishWords = Regex("[A-Z]+(?=[A-Z][a-z])|[A-Z]?[a-z]+|[A-Z]+")

    fun taskTerms(id: String, description: String): String = englishWords.findAll("$id $description")
        .mapNotNull { taskWords[it.value.lowercase(java.util.Locale.ROOT)] }.distinct().joinToString(" ")

    fun source(id: String, namespace: String): String = when {
        id in terminalTools -> "android 安卓本机 linux 指定实例 发行版"
        id == "input_text" -> "android 安卓设备 adb 无线调试"
        id in guiNativeTools -> "android 安卓设备 虚拟屏 手机控制"
        id == "plugin" || id.startsWith("plugin__") -> "plugin2 二代插件 新版插件"
        id.startsWith("pkg_") -> "旧版扩展包 旧插件"
        namespace == "mcp" || id.startsWith("mcp_") -> "mcp 外部工具协议"
        namespace == "desktop" || namespace == "ssh" -> "远端电脑 远程电脑"
        id == "cloud_document" || id == "cloud_media" -> "云端 云服务"
        id == "connector_call" -> "连接器 外部接口"
        else -> ""
    }

    private val terminalTools = setOf("terminal", "terminal_job", "terminal_daemon")
    private val guiNativeTools = setOf(
        "observe_screen", "launch_app", "search_apps", "tap_element", "tap", "tap_area",
        "type_text", "press_key", "scroll", "scroll_element", "present_to_user", "release_gui",
        "wait_for_text", "wait_for_package",
    )
}

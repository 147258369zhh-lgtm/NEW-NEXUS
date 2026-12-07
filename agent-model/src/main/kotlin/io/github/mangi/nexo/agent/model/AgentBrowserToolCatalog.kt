package io.github.mangi.nexo.agent.model

import org.json.JSONArray
import org.json.JSONObject

object AgentBrowserToolCatalog {
    fun appendTo(tools: JSONArray) {
        tools.put(
            AgentToolSchema.function(
                name = "browser_use",
                description = "操作 Nexo 同会话共享的多标签内置浏览器，不会切换到外部浏览器。一次调用只执行一个 action；通常先 navigate（仅允许 http:// 或 https://，或用 preview_file 预览工作区本地 HTML 网页），再优先调用 inspect 一次性获取带 Set-of-Marks 短编号（e1..e80，支持开放 Shadow DOM 穿透）的可交互元素、结构化 DOM 树、控制台、网络、Storage、iframe 数量与待处理弹窗，随后直接用 ref（如 \"e12\"）执行 click/type/select_option/hover/scroll/drag_and_drop/upload_file，或用 list_frames/switch_frame 进入同源 iframe；必要时再用 get_dom_tree、get_console、get_network、capture_network（开启 JSON/API 响应体捕获）、get_storage、get_readable、find_elements、eval_js、handle_dialog、save_archive（MHTML/PDF/Markdown 归档）、set_viewport、set_user_agent 与智能等待（wait_for_selector/wait_for_network_idle/wait_for_text/wait_for_url/wait_for_response）；仅在需要视觉核验时调用 screenshot（支持 annotate=true 视觉标号与 full_page=true 整页长截图）。支持多标签并行（tab_list、tab_new、tab_switch、tab_close）与授权工作区文件上传/托管下载（upload_file、get_downloads，含 blob:/data: 导出）。访问本地开发服务器（http://127.0.0.1:PORT 或 http://localhost:PORT）和工作区网页均直接用本工具验收，不要使用系统截屏。遇到用户登录、验证码、网站授权或扫码，应调用 open_for_user 打开当前网页供用户接管，随后立即调用 request_user_input 等待用户操作并确认；接管期间不得继续浏览器动作；用户返回并确认后先重新读取页面状态再继续。不要索要密码、验证码或登录Cookie。需要把URI显式交给外部应用时使用 open_uri。",
                parameters = JSONObject()
                    .put("type", "object")
                    .put(
                        "properties",
                        JSONObject()
                            .put(
                                "action",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "本次唯一执行的浏览器动作。")
                                    .put(
                                        "enum",
                                        JSONArray()
                                            .put("navigate")
                                            .put("preview_file")
                                            .put("open_for_user")
                                            .put("inspect")
                                            .put("get_dom_tree")
                                            .put("get_readable")
                                            .put("get_text")
                                            .put("find_elements")
                                            .put("click")
                                            .put("type")
                                            .put("select_option")
                                            .put("hover")
                                            .put("press_key")
                                            .put("drag_and_drop")
                                            .put("scroll")
                                            .put("screenshot")
                                            .put("get_page_info")
                                            .put("get_console")
                                            .put("get_network")
                                            .put("capture_network")
                                            .put("get_storage")
                                            .put("list_frames")
                                            .put("switch_frame")
                                            .put("eval_js")
                                            .put("handle_dialog")
                                            .put("tab_list")
                                            .put("tab_new")
                                            .put("tab_switch")
                                            .put("tab_close")
                                            .put("upload_file")
                                            .put("get_downloads")
                                            .put("save_archive")
                                            .put("set_viewport")
                                            .put("set_user_agent")
                                            .put("go_back")
                                            .put("go_forward")
                                            .put("reload")
                                            .put("wait_for_selector")
                                            .put("wait_for_network_idle")
                                            .put("wait_for_text")
                                            .put("wait_for_url")
                                            .put("wait_for_response")
                                            .put("macro_record_start")
                                            .put("macro_record_stop")
                                            .put("macro_list")
                                            .put("macro_run")
                                            .put("macro_delete")
                                            .put("profile_save")
                                            .put("profile_switch")
                                            .put("profile_list")
                                            .put("profile_delete")
                                            .put("export_cookies"),
                                    ),
                            )
                            .put(
                                "url",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "navigate 或 tab_new 要访问的网页地址（仅允许 http:// 或 https://，支持 http://127.0.0.1:PORT 等本地开发服务器）。"),
                            )
                            .put(
                                "path",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "preview_file 预览或 upload_file 上传的授权工作区本地文件路径（支持 /workspace/... 或相对工作区路径）。"),
                            )
                            .put(
                                "handle_id",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "可选的跨运行时 Artifact Handle ID（如 nexo-handle://workspace_file/...），用于 preview_file、upload_file、navigate 或 tab_new 自动解析本地路径或 URL。"),
                            )
                            .put(
                                "artifact_id",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "可选的旧版 Artifact ID（兼容 handle_id），用于 preview_file 或 upload_file 自动解析本地路径。"),
                            )
                            .put(
                                "tab_id",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "目标标签页 ID（如 tab_1），用于 tab_switch、tab_close 或指定某标签页并行执行读取/交互操作。"),
                            )
                            .put(
                                "ref",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "inspect 或 find_elements 返回的 Set-of-Marks 短元素编号（如 \"e1\"..\"e80\"），可用于 click、type、select_option、hover、press_key、scroll、drag_and_drop、upload_file、get_text。"),
                            )
                            .put(
                                "selector",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "CSS selector（自动穿透开放 Shadow DOM），可用于 inspect、get_dom_tree、click、type、select_option、hover、press_key、drag_and_drop、scroll、upload_file、get_text、find_elements 或 wait_for_selector。"),
                            )
                            .put(
                                "target_ref",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "drag_and_drop 的放置目标元素短编号（如 \"e8\"）。"),
                            )
                            .put(
                                "target_selector",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "drag_and_drop 的放置目标 CSS selector。"),
                            )
                            .put(
                                "target_coordinate_x",
                                JSONObject()
                                    .put("type", "integer")
                                    .put("description", "drag_and_drop 的放置目标视口 X 坐标。"),
                            )
                            .put(
                                "target_coordinate_y",
                                JSONObject()
                                    .put("type", "integer")
                                    .put("description", "drag_and_drop 的放置目标视口 Y 坐标。"),
                            )
                            .put(
                                "max_depth",
                                JSONObject()
                                    .put("type", "integer")
                                    .put("description", "inspect 或 get_dom_tree 的 DOM 遍历最大深度（1-10）。"),
                            )
                            .put(
                                "max_nodes",
                                JSONObject()
                                    .put("type", "integer")
                                    .put("description", "inspect 或 get_dom_tree 的 DOM 最大节点数（1-300）。"),
                            )
                            .put(
                                "max_items",
                                JSONObject()
                                    .put("type", "integer")
                                    .put("description", "inspect 或 find_elements 每页最多返回的可交互元素数量（1-80）。"),
                            )
                            .put(
                                "limit",
                                JSONObject()
                                    .put("type", "integer")
                                    .put("description", "get_console、get_network、get_downloads、inspect 或 find_elements 的最大返回条目数。"),
                            )
                            .put(
                                "errors_only",
                                JSONObject()
                                    .put("type", "boolean")
                                    .put("description", "inspect、get_console 或 get_network 时是否仅返回报错条目，默认 false。"),
                            )
                            .put(
                                "text",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "type 要输入的文本或 wait_for_text 要等待的文本。输入内容只会发送给工具，不会显示在运行摘要中。"),
                            )
                            .put(
                                "clear",
                                JSONObject()
                                    .put("type", "boolean")
                                    .put("description", "type 输入前是否清空原有内容，默认 true；设为 false 可在末尾追加文本。"),
                            )
                            .put(
                                "submit",
                                JSONObject()
                                    .put("type", "boolean")
                                    .put("description", "type 输入后是否提交所在表单，默认 false。"),
                            )
                            .put(
                                "trusted",
                                JSONObject()
                                    .put("type", "boolean")
                                    .put("description", "click 时是否派发原生 Android MotionEvent 可信触摸事件（用于反爬或 Canvas 元素），默认 false。"),
                            )
                            .put(
                                "value",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "select_option 按 option.value 匹配的下拉框选项值。"),
                            )
                            .put(
                                "label",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "select_option 按可见选项文本匹配的下拉框标签。"),
                            )
                            .put(
                                "index",
                                JSONObject()
                                    .put("type", "integer")
                                    .put("description", "select_option 按 0 起始下标匹配的下拉框选项索引。"),
                            )
                            .put(
                                "checked",
                                JSONObject()
                                    .put("type", "boolean")
                                    .put("description", "select_option 设置 checkbox/radio/switch 的勾选状态；省略时切换当前状态。"),
                            )
                            .put(
                                "key",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "press_key 要派发的按键名（如 Enter、Escape、Tab、Backspace、Space、ArrowUp/Down/Left/Right 或单字符）。"),
                            )
                            .put(
                                "ctrl",
                                JSONObject()
                                    .put("type", "boolean")
                                    .put("description", "press_key 是否同时按住 Ctrl 修饰键，默认 false。"),
                            )
                            .put(
                                "meta",
                                JSONObject()
                                    .put("type", "boolean")
                                    .put("description", "press_key 是否同时按住 Meta/Command 修饰键，默认 false。"),
                            )
                            .put(
                                "shift",
                                JSONObject()
                                    .put("type", "boolean")
                                    .put("description", "press_key 是否同时按住 Shift 修饰键，默认 false。"),
                            )
                            .put(
                                "alt",
                                JSONObject()
                                    .put("type", "boolean")
                                    .put("description", "press_key 是否同时按住 Alt 修饰键，默认 false。"),
                            )
                            .put(
                                "coordinate_x",
                                JSONObject()
                                    .put("type", "integer")
                                    .put("description", "click、type、select_option、hover、press_key 或 drag_and_drop 的视口 X 坐标，和 coordinate_y 一起使用。"),
                            )
                            .put(
                                "coordinate_y",
                                JSONObject()
                                    .put("type", "integer")
                                    .put("description", "click、type、select_option、hover、press_key 或 drag_and_drop 的视口 Y 坐标，和 coordinate_x 一起使用。"),
                            )
                            .put(
                                "amount",
                                JSONObject()
                                    .put("type", "integer")
                                    .put("description", "scroll 的滚动像素量。"),
                            )
                            .put(
                                "direction",
                                JSONObject()
                                    .put("type", "string")
                                    .put("enum", JSONArray().put("up").put("down").put("left").put("right"))
                                    .put("description", "scroll 的滚动方向（支持垂直 up/down 与水平 left/right）。"),
                            )
                            .put(
                                "offset",
                                JSONObject()
                                    .put("type", "integer")
                                    .put("description", "get_readable、get_text、inspect、get_dom_tree 或 find_elements 的起始分页偏移，默认 0。"),
                            )
                            .put(
                                "max_chars",
                                JSONObject()
                                    .put("type", "integer")
                                    .put("description", "get_readable 或 get_text 最多返回的文本字符数。"),
                            )
                            .put(
                                "read_image",
                                JSONObject()
                                    .put("type", "boolean")
                                    .put("description", "screenshot 时是否把截图附给模型直接查看，默认 true。"),
                            )
                            .put(
                                "annotate",
                                JSONObject()
                                    .put("type", "boolean")
                                    .put("description", "screenshot 时是否临时在视口可交互元素上绘制 [e1]/[e2] 视觉编号徽标并在截图后自动清除，默认 false。"),
                            )
                            .put(
                                "full_page",
                                JSONObject()
                                    .put("type", "boolean")
                                    .put("description", "screenshot 时是否滚动拼接整页长截图（最高 8000px，结束后恢复原滚动位置），默认 false。"),
                            )
                            .put(
                                "frame",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "switch_frame 的目标 iframe：可传索引字符串（如 \"0\"）、name、id、src 子串，或 \"top\" 切回主文档。"),
                            )
                            .put(
                                "script",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "eval_js 在当前页面或已切换的 iframe 上下文中执行的 JavaScript 表达式或语句块。"),
                            )
                            .put(
                                "accept",
                                JSONObject()
                                    .put("type", "boolean")
                                    .put("description", "handle_dialog 是否确认/接受待处理的 JS 弹窗（alert/confirm/prompt/beforeunload），默认 true；false 表示取消。"),
                            )
                            .put(
                                "prompt_text",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "handle_dialog 响应 prompt 弹窗时填入的文本。"),
                            )
                            .put(
                                "dialog_id",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "handle_dialog 指定处理的弹窗 ID（如 dlg_1）；省略时处理队首弹窗。"),
                            )
                            .put(
                                "enabled",
                                JSONObject()
                                    .put("type", "boolean")
                                    .put("description", "capture_network 是否开启 fetch/XHR 响应体捕获（自动脱敏 Bearer/JWT/密码），默认 true。"),
                            )
                            .put(
                                "include_bodies",
                                JSONObject()
                                    .put("type", "boolean")
                                    .put("description", "get_network、inspect 或 wait_for_response 是否在返回结果中包含已捕获的响应体。"),
                            )
                            .put(
                                "url_pattern",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "capture_network、get_network、wait_for_url 或 wait_for_response 匹配的 URL 正则或子串模式。"),
                            )
                            .put(
                                "max_body_chars",
                                JSONObject()
                                    .put("type", "integer")
                                    .put("description", "capture_network 单条响应体的最大保留字符数（512-8192）。"),
                            )
                            .put(
                                "from_now",
                                JSONObject()
                                    .put("type", "boolean")
                                    .put("description", "wait_for_response 是否只匹配调用之后新到达的响应，默认 false。"),
                            )
                            .put(
                                "state",
                                JSONObject()
                                    .put("type", "string")
                                    .put("enum", JSONArray().put("visible").put("attached").put("hidden"))
                                    .put("description", "wait_for_selector 等待的元素状态，默认 visible。"),
                            )
                            .put(
                                "idle_ms",
                                JSONObject()
                                    .put("type", "integer")
                                    .put("description", "wait_for_network_idle 要求的无在途请求静默毫秒数（默认 500）。"),
                            )
                            .put(
                                "case_sensitive",
                                JSONObject()
                                    .put("type", "boolean")
                                    .put("description", "wait_for_text 是否区分大小写，默认 false。"),
                            )
                            .put(
                                "format",
                                JSONObject()
                                    .put("type", "string")
                                    .put("enum", JSONArray().put("mhtml").put("pdf").put("markdown").put("playwright").put("netscape"))
                                    .put("description", "save_archive 的归档格式（mhtml/pdf/markdown）或 export_cookies 的导出格式（playwright/netscape）。"),
                            )
                            .put(
                                "file_name",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "save_archive 自定义输出文件名（可选）。"),
                            )
                            .put(
                                "preset",
                                JSONObject()
                                    .put("type", "string")
                                    .put("enum", JSONArray().put("desktop").put("mobile"))
                                    .put("description", "set_viewport 或 set_user_agent 的设备预设（desktop 或 mobile）。"),
                            )
                            .put(
                                "width",
                                JSONObject()
                                    .put("type", "integer")
                                    .put("description", "set_viewport 的自定义视口宽度像素（320-1920）。"),
                            )
                            .put(
                                "height",
                                JSONObject()
                                    .put("type", "integer")
                                    .put("description", "set_viewport 的自定义视口高度像素（480-3000）。"),
                            )
                            .put(
                                "user_agent",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "set_user_agent 的自定义 User-Agent 字符串。"),
                            )
                            .put(
                                "stealth",
                                JSONObject()
                                    .put("type", "boolean")
                                    .put("description", "set_user_agent 是否移除 WebView 标识（; wv)），默认 false。"),
                            )
                            .put(
                                "timeout_ms",
                                JSONObject()
                                    .put("type", "integer")
                                    .put("description", "navigate、wait_for_selector、wait_for_network_idle、wait_for_text、wait_for_url 或 wait_for_response 的超时毫秒数。"),
                            )
                            .put(
                                "macro_name",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "macro_record_start、macro_run 或 macro_delete 指定的浏览器宏名称（1-64 位字母数字._-）。"),
                            )
                            .put(
                                "description",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "macro_record_start 的可选宏简介。"),
                            )
                            .put(
                                "save",
                                JSONObject()
                                    .put("type", "boolean")
                                    .put("description", "macro_record_stop 是否保存已录制步骤，默认 true。"),
                            )
                            .put(
                                "max_steps",
                                JSONObject()
                                    .put("type", "integer")
                                    .put("minimum", 1)
                                    .put("maximum", 60)
                                    .put("description", "macro_run 单次回放最大步骤数（1-60）。"),
                            )
                            .put(
                                "profile_name",
                                JSONObject()
                                    .put("type", "string")
                                    .put("description", "profile_save、profile_switch 或 profile_delete 的配置档名（[a-z0-9_-]{1,32}，如 default/work/personal）。"),
                            )
                            .put(
                                "domains",
                                JSONObject()
                                    .put("type", "array")
                                    .put("items", JSONObject().put("type", "string"))
                                    .put("description", "export_cookies（必填非空，禁用通配符 *）或 profile_save/profile_switch 作用的显式域名列表。"),
                            )
                            .put(
                                "ttl_seconds",
                                JSONObject()
                                    .put("type", "integer")
                                    .put("minimum", 1)
                                    .put("maximum", 1800)
                                    .put("description", "export_cookies 临时 0600 Cookie 文件有效期秒数（默认 300，最大 1800，到期自动销毁）。"),
                            ),
                    )
                    .put("required", JSONArray().put("action")),
            ),
        )
    }
}

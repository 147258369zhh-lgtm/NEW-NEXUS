# Nexo

**A Local-First, Full-Stack AI Agent Workbench for Android 13+ (ARM64)**

Nexo (`io.github.zhh_lgtm.nexo`) unifies **long-horizon single-agent execution**, **structured multi-agent meeting rooms**, **multi-provider cloud routing + Magpie (喜鹊) account bridging + on-device GGUF/MNN LLMs**, **5-layer structured memory & local Markdown knowledge base**, **process-isolated Plugin 2.0 micro-apps + MCP/Skills**, **a unified 4-red-line safety & approval engine**, **a rootless Ubuntu PRoot Linux environment**, **built-in wireless ADB & isolated accessibility automation**, **embedded Tailscale (`tsnet`) mesh networking**, and **an adaptive Liquid Glass visual engine** inside a single standalone Android application.

[简体中文](README.md) · [English](README_EN.md) · [Download Latest Release (`v1.0.0`)](https://github.com/147258369zhh-lgtm/NEW-NEXUS/releases/latest) · [Project Architecture](docs/PROJECT.md) · [Acknowledgements & References](#acknowledgements--references) · [Third-Party Notices](docs/THIRD_PARTY_NOTICES.md)

---

## Live Device Screenshots

<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/Screenshots/01-home-chat.jpg" alt="Agent Chat Stage & Particle Core" /><br />
      <sub><b>1. Agent Chat Stage</b><br />Gravitational particle core, Chat/Full-Access toggle & Liquid Glass composer</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/Screenshots/02-meeting-room.jpg" alt="Multi-Agent Meeting Room" /><br />
      <sub><b>2. Multi-Agent Meeting Room</b><br />Phased host coordination, specialist reports & stage consensus</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/Screenshots/03-settings-models.jpg" alt="Settings: Models & Agent Extensions" /><br />
      <sub><b>3. Models & Agent Hub</b><br />Cloud routing, local offline LLMs, characters, subagents & automations</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/Screenshots/04-memory-learning.jpg" alt="Memory & Self-Learning Center" /><br />
      <sub><b>4. Memory & Self-Learning</b><br />5-layer memory, conflict inbox, entity graph, knowledge base & Skill evolution</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="25%">
      <img src="docs/Screenshots/05-prompt-injection.jpg" alt="Prompt Injection Workbench" /><br />
      <sub><b>5. Prompt Injection</b><br />Scoped templates, history depth, structural validation & governance</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/Screenshots/06-extension-center.jpg" alt="Extension Center & Micro-Apps" /><br />
      <sub><b>6. Extension Center</b><br />Skills, MCP, Connectors & sandboxed Plugin 2.0 micro-apps</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/Screenshots/07-settings-system.jpg" alt="Security, Linux, Tailscale & System" /><br />
      <sub><b>7. Security, Linux & Mesh</b><br />Approval inbox, Ubuntu container, Tailscale, Root enhancements & backup</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/Screenshots/08-appearance-glass.jpg" alt="Appearance & Liquid Glass Studio" /><br />
      <sub><b>8. Appearance Studio</b><br />Live preview card, Clear/Frosted Liquid Glass, canvas contrast & bundled fonts</sub>
    </td>
  </tr>
</table>

---

## Download, Installation & Updates (`v1.0.0`)

- **Latest Stable Release**: `v1.0.0` (`versionCode = 2026120703`)
- **Application ID**: `io.github.zhh_lgtm.nexo` (completely independent identity, installable alongside legacy Eta without overwriting)
- **System Requirements**: Android 13 (API 33)+ on `arm64-v8a` (all 23 bundled native libraries are `16 KiB` page-aligned)
- **Official Signed APK**: Download `Nexo-v1.0.0.apk` from **[GitHub Releases](https://github.com/147258369zhh-lgtm/NEW-NEXUS/releases/latest)**
- **In-App Auto Updater**: Go to **Settings → About, Updates & Diagnostics → Check for updates** to query the latest non-draft GitHub Release and upgrade seamlessly in place.

---

## Complete Feature Guide

### 1. Agent Chat Workbench & Offline Rich-Media Rendering
- **Interactive Particle Stage & Floating Glass Composer**: Real-time physics particle core (`NEXO` dot-matrix signature, gravitational rings, nebula animations) paired with a floating Liquid Glass composer bar featuring one-tap switching between **Chat Mode** and **Full-Access Agent Mode**, quick new-chat creation, multimodal attachments, per-session tool toggles, reasoning effort controls, and instant model switching.
- **Conversation Organization & Navigation**:
  - **Conversation Branches**: Fork any conversation turn to compare alternate prompts or models and switch across branch timelines without data loss.
  - **Interactive Chat Scrubber Timeline**: Press and drag the right-edge timeline rail to jump directly between questions in long transcripts.
  - **Folders, Auto-Archive & Insights**: Organize threads into folders, configure automatic archiving (e.g., `7-day archive`), search full-text history, view conversation analytics, and inspect per-reply **`duration · tok/s`** badges.
- **100% Offline Inline Visual Previews**:
  - **Offline Sandboxed Mermaid 11**: Renders `flowchart`, `sequenceDiagram`, `stateDiagram-v2`, `erDiagram`, `classDiagram`, `pie`, `gantt`, and more inside a strict-CSP zero-network WebView sandbox with instant `Preview / Source` toggle and fullscreen zoom.
  - **Offline Charts, SVG, Math & Web Artwork**: Self-contained Chart.js / ECharts / JSON renderer (bar, horizontal bar, stacked bar, line, area, pie/doughnut, radar, scatter), safe native AndroidSVG rendering, fullscreen HTML `WebArtwork` sandbox, and offline `KaTeX` math typesetting.
  - **Documents & Standalone Notepad**: Adaptive multi-image grid, fullscreen video player, native PDF preview, Office/WPS document handoff (`.docx`, `.wps`, `.xlsx`, `.et`, `.pptx`, `.dps`), and a floating **Standalone Notepad** for quick capture.

### 2. Multi-Agent Meeting Room
- **Structured Multi-Phase Moderation**: Live top progress tracker (e.g., `Stage 2/2 · Host Summary`) orchestrates structured phases—independent specialist analysis, cross-review, and host synthesis—rather than chaotic free-for-all chat.
- **Heterogeneous Specialist Agents**: Assign a **Host Coordinator** alongside domain experts (e.g., performance analyst, runtime architect, security reviewer), each backed by its own LLM provider, system persona, and tool permissions.
- **Consensus Cards & Actionable Outputs**: Collapsible **Stage Consensus** banners, per-expert word-count badges and expandable reports, targeted `@member` follow-up prompts, and one-tap export of host conclusions into the **Standalone Notepad** or **Automated Tasks**.

### 3. Cloud Routing, Magpie (喜鹊) Bridging, On-Device LLMs & Full-Duplex Voice
- **Multi-Provider Cloud Routing**:
  - First-class support for OpenAI (`Responses API` & `Chat Completions`), Anthropic `Messages API`, Google Gemini / Vertex, DeepSeek, Alibaba Bailian (Qwen), Kimi, MiniMax, StepFun, Z.ai / ChatGLM, Xiaomi MiMo, SiliconFlow, OpenRouter, 302.AI, AiHubMix, ModelScope, Baidu, Huawei Cloud, and custom endpoints.
  - Bundled offline `models.dev` capability catalog snapshot, **Ordered Model Fallback**, stream-interruption retry that preserves completed tool outputs, and safe custom header filtering.
- **Magpie (喜鹊) Multi-Account Bridge**:
  - Ships an ARM64 native `embedded-magpie` worker with in-app login flows to bridge Magpie accounts and developer coding assistants (Qoder, Trae, WorkBuddy, GitHub Copilot, etc.) into Nexo's unified model picker with automatic token refresh.
- **On-Device Offline LLMs (GGUF & MNN)**:
  - Integrates `IRIDIS` (`llama.cpp` + `MNN`) ARM64 native inference with CPU vector optimizations and automatic OpenCL GPU fallback.
  - Download or import `.gguf` files and `MNN` model folders/archives directly on phone; features single-instance residency, KV-cache prefix reuse, first-token warmup, idle auto-unload, and low-memory crash-tombstone protection.
- **Full-Duplex Voice & Digital Assistant**:
  - Window-isolated Liquid Glass dictation capsule in both Chat and Meeting Room with live audio spectrum bars, pause/resume, swipe-up gestures, offline `sherpa-onnx` ASR + system/cloud speech recognition, multi-voice TTS with background `ReadAloudPlaybackService`, and Android default Digital Assistant integration.

### 4. Five-Layer Memory, Entity Graph, Local Knowledge Base & Self-Learning
- **Five-Layer Memory Architecture**:
  1. **Long-Term Personal Memory**: Persistent facts, preferences, and user identity;
  2. **Project Memory**: Per-project architecture notes, conventions, and decisions;
  3. **Episodic & Event Memory**: Daily episodic capsules and timestamped timeline events;
  4. **Working & Experience Memory**: Task progress, active context, and reusable troubleshooting playbooks;
  5. **Conflict Inbox**: Surfaces contradictions between newly extracted facts and existing memories for explicit user review instead of silent overwriting.
- **Interactive Memory Relationship Graph**: Visualizes entity links across people, projects, concepts, and document tags.
- **Local Markdown Knowledge Base**: Converts PDFs, DOCX files, and web articles locally (via jsoup) into chunked Markdown sections and structured micro-tables (`knowledge_search`, `knowledge_read_section`, `knowledge_table_query`, `knowledge_table_upsert`), invoked strictly on demand.
- **Persona, Skill Evolution & Hybrid Vector Index**: Markdown-based long-term **Persona** rules, automatic **Skill Evolution** suggestions distilled from real runs, and on-device Embedding vector search with automatic lexical fallback.

### 5. Character Library, Prompt Injection Workbench & Subagents
- **Character Library**: Author and switch rich agent character profiles with dedicated context and behavior settings.
- **Prompt Injection Workbench**: Organized into **Profiles**, **Scopes** (chat, meeting planning, meeting execution, background tasks), **Import/Export**, and **Governance**—supporting System/Developer/pre/post-turn templates, history depth limits, static schema validation, live prompt assembly preview, and injection auditing.
- **Subagent Orchestration**: Delegate parallel research, coding, or verification tasks to isolated subagents without polluting main conversation context.

### 6. Extension Center: Skills · MCP · Connectors · Process-Isolated Plugin 2.0
- **Skills**: Built-in and community skill catalogs, runtime tool mounting, and ZIP skill-pack backup/replacement.
- **MCP Workshop (Model Context Protocol)**: Remote `SSE` / `Streamable HTTP` and local Linux `Stdio` MCP servers, curated presets, `nexo://capability-oauth/callback` OAuth 2.0 PKCE loop, and encrypted credential vault recovery.
- **Service Connectors**: 180+ audited service connector presets, OpenAPI import, email (IMAP/SMTP/Outlook OAuth), cloud drives (115, 123, WebDAV), and shared local workspace folders.
- **Plugin 2.0 Sandboxed Micro-Apps**:
  - **Strict `:plugin2` Isolated Process**: Powered by QuickJS + declarative UI bridging; third-party plugins execute exclusively inside an isolated Android sandbox process (`isolatedProcess="true"`), never inside the main UI process, backed by an upfront security audit dialog.
  - **5 Built-In Native Micro-Apps**: **Target Locator** (multilateration coordinate solver), **Xiangqi Chess AI** (Alpha-Beta search Chinese Chess), **Audio Particles** (microphone-driven fullscreen particle visualizer), **Data Workbench** (personal BI table, live SVG charts & CSV import/export), and **Field Inspection Pro** (engineering inspection checklists, defect tickets & report export).

### 7. Proactive Assistant, Automation Center & Usage/Cost Metrics
- **Proactive Assistant**: Context-aware digest and timely suggestions honoring quiet hours and user policies.
- **Automation Center**: Scheduled (Cron/periodic), system-event, and location-triggered autonomous agent jobs with visual editor, background monitor service, and execution history.
- **Run Metrics & Token Cost Analytics**: Dedicated metrics database tracking input/output/cached tokens, TTFT, total latency, custom per-model pricing, upstream balance queries, and interactive cost trend charts.

### 8. Unified 4-Red-Line Safety Engine, Device Control, Rootless Ubuntu & Tailscale
- **Unified PolicyEngine**:
  - Enforces identical permission and side-effect policies across local chat runs, `nexo_control`, Plugin 2.0, and inbound A2A tasks under **Full Access**, **Smart Approval** (deterministic local rules + narrowed real-user click preference evidence, zero extra LLM reviewer latency), or **Manual Approval**.
  - **Four Unconditional Hard Red Lines** (always require an explicit local confirmation dialog in *every* mode, including Full Access, and never enter auto-learning):
    1. **Real financial, payment, or transfer actions** (detected by scene/app/capability/protected-list rather than naive parameter substrings);
    2. **Mass irreversible destruction** (bulk media/file deletion, recursive storage wipes, app uninstall, partition flashing);
    3. **Unsolicited outbound social messaging or public posting** not explicitly requested by the user in chat;
    4. **External egress of sensitive read-only data** (passwords/credentials, SMS OTPs protected by `OtpPlaceholderVault`, clipboard, contacts, SMS/call logs, bills/orders, precise GPS location) to external URLs, connectors, or social channels.
  - **Zero-Thread Pending Approval Inbox**: Timed-out or unanswered approval prompts suspend cleanly to `WAITING_FOR_APPROVAL` in a durable inbox (`0` blocked threads) so long runs can resume anytime instead of crashing.
- **Android Device Control & Multi-Tab Agent Browser**:
  - Built-in multi-tab Agent Browser with Set-of-Marks (SoM) visual grounding, DOM inspection, isolated Cookie vaults, QR scanner, macro engine, and Playwright cookie bridging.
  - Pure-Go embedded wireless ADB client (`SPAKE2` pairing + Conscrypt `ADB-over-TLS` right on the phone without a PC), process-isolated `:accessibility` automation, Virtual Display execution, and optional **Root / Shizuku / Xposed (DexKit)** system enhancements.
- **Rootless Ubuntu Linux & Remote Dev**:
  - Bundled ARM64 `PRoot + talloc + libandroid-shmem + libnexo_pty` rootless Linux environment supporting **Ubuntu** (plus Debian/Alpine), multi-tab JetBrains Mono terminal, Linux file manager, `/workspace` sharing, local OpenAI proxy bridge, and SHA-256-verified optional toolchains (`uv`, `Node.js`, `JADX`, `Apktool`, `smali/baksmali`).
- **Embedded Tailscale (`tsnet`), A2A Pairing & IM Relay**:
  - Pure-Go `embedded-tsnet` userspace mesh networking (connects to your Tailnet with in-app OAuth login without occupying Android's system VPN slot), encrypted **A2A** peer pairing (remote inbound peers never inherit Full Access and honor per-peer allowlists), and IM relay bridging.

### 9. Liquid Glass Visual Engine, Appearance Studio & Encrypted Migration
- **Adaptive Dual Skins & Live Top Preview**:
  - Switch between **Liquid Glass** (**Clear** or **Frosted**, powered by live `LayerBackdrop` sampling, AGSL optical edge refraction, and rounded press ripples) and **Classic** cards, with an interactive **Live Preview Card** pinned at the top of Appearance Studio.
- **Independent Surface-to-Canvas Contrast Slider**:
  - Preserves pure foreground card, switch, and button colors while smoothly dimming, graying, or softening only the underlying background canvas for effortless visual hierarchy; also supports light/dark themes and true **OLED Pure Black**.
- **High-Freedom DIY, Wallpapers, Desktop Pet & Licensed Fonts**:
  - Material You dynamic colors, preset accents, custom `HEX` picker, independent card/composer corner radii, typography tuning, custom chat wallpapers, an expressive multi-state **Desktop Pet**, and legitimately bundled commercial-free fonts (**OPPO Sans 4.0**, **HarmonyOS Sans**, **JetBrains Mono**) with full UI scaling.
- **Switch-Phone Encrypted Backup & SAF Migration**:
  - Full logical SQL snapshots + keystore-wrapped `.nexo-backup` archives, plus validated Android SAF import for legacy Eta migration packages (never reading another app's private data directory).

---

## Modular Architecture

Multi-module boundaries and file-size baselines are enforced automatically by Gradle `checkNexoArchitecture` and `scripts/verify_nexo_identity.py`:

| Module | Responsibility |
| --- | --- |
| `:app` | Android host shell, navigation routes, screens, Room databases, system & foreground services |
| `:kernel-api` | Pure Kotlin/JVM core contracts (strictly free of Android, Compose, Room, Miuix, and `:app` imports) |
| `:application-api` | Shared configuration models, switch-phone backup contracts, and cross-module state |
| `:agent-run` · `:agent-approval` · `:tool-permissions` | Turn driver loop, unified `PolicyEngine`, 4-red-line detector, OTP vault, and tool exposure/execution parity |
| `:agent-model` · `:agent-memory` · `:agent-voice` | Cloud & on-device LLM clients/fallbacks, 5-layer memory & temporal graph, ASR/TTS engines |
| `:agent-android` · `:agent-browser` · `:plugin-runtime` · `:run-metrics` | Device automation, multi-tab agent browser, QuickJS sandbox runtime, token/cost telemetry |
| `:ui-foundation` · `:ui-chat` · `:ui-metrics` · `:ui-plugins` · `:ui-providers` · `:ui-automation` · `:ui-terminal` · `:ui-capabilities` | Liquid Glass tokens & rounded press primitives, chat timeline, cost charts, plugin canvas, provider setup, automation UI, terminal console, capability center |
| `native/embedded-magpie` · `native/embedded-adb` · `native/embedded-tsnet` | ARM64 native Magpie bridge worker, wireless ADB client, and embedded Tailscale `tsnet` engine |

---

## Building from Source

- **JDK**: 25 (Adoptium Temurin 25 recommended)
- **Android SDK**: `compileSdk = 37` · `minSdk = 33` · `targetSdk = 37` (with NDK & CMake)
- **Python 3**: Runs identity/brand verification and fetches pinned Go toolchains when building `native/embedded-*` binaries

```powershell
python scripts/verify_nexo_identity.py
.\gradlew.bat --no-configuration-cache checkNexoBaseline :app:assembleDebug
.\scripts\build-release.ps1
```

> Never commit signing keystores (`.jks` / `.keystore` / `signing.properties`) or plaintext API credentials.

---

## Acknowledgements & References

Nexo builds upon and draws inspiration from many remarkable open-source projects. We extend our sincere gratitude to their authors and communities:

- **[Eta (`Mangi-11/Eta`)](https://github.com/Mangi-11/Eta)** and **[Eta-por (`Oo0520/Eta-por`)](https://github.com/Oo0520/Eta-por)**: Nexo evolved from the Eta Android agent project, which provided the foundational mobile agent loop, conversation flow, tooling, memory, and terminal capabilities; Nexo establishes an independent application identity (`io.github.zhh_lgtm.nexo`), modular architecture gates, unified 4-red-line `PolicyEngine`, isolated `:plugin2` sandbox process, and Liquid Glass UI engine.
- **[Magpie / 喜鹊 (`yetone/magpie`)](https://github.com/yetone/magpie)**: Provided the core multi-platform account bridging implementation and protocol foundation for Nexo's ARM64 `embedded-magpie` worker (MIT License).
- **[Miuix (`compose-miuix-ui/miuix`)](https://github.com/compose-miuix-ui/miuix)**, **[Glasmio (`NEORUAA/Glasmio`)](https://github.com/NEORUAA/Glasmio)**, and **[COUI (`suqi8/coui`)](https://github.com/suqi8/coui)**: Miuix powers our Compose component and blur foundation, while Glasmio and ColorOS / COUI inspired our Liquid Glass optical refraction and classic grouped settings hierarchy.
- **[Operit (`AAswordman/Operit`)](https://github.com/AAswordman/Operit)** and **QuickJS**: Provided the JNI wrapper and runtime foundation for JavaScript plugin execution.
- **[IRIDIS (`WWRJ3321/IRIDIS`)](https://github.com/WWRJ3321/IRIDIS)**, **llama.cpp**, and **MNN**: Provided the 16 KiB-aligned ARM64 on-device GGUF/MNN inference libraries and model lifecycle patterns.
- **[PRoot](https://github.com/termux/proot)**, **talloc**, and **[libandroid-shmem](https://github.com/termux/libandroid-shmem)**: Enable Nexo's rootless Linux container environment.
- **[Tailscale (`tsnet`)](https://github.com/tailscale/tailscale)**, **[android-wireless-debug](https://github.com/xswl369/android-wireless-debug)**, and **[Conscrypt](https://github.com/google/conscrypt)**: Power embedded userspace mesh networking, on-device wireless ADB `SPAKE2` pairing, and `ADB-over-TLS`.
- **[sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx)**, **[Pi Coding Agent](https://github.com/earendil-works/pi)**, **[OmniBot](https://github.com/omnimind-ai/OmniBot)**, **[DexKit](https://github.com/LuckyPray/DexKit)**, **[models.dev](https://models.dev/)**, **[Lobe Icons](https://github.com/lobehub/lobe-icons)**, **[AI Edge Gallery](https://github.com/google-ai-edge/gallery)**, **Mermaid**, and **KaTeX**: Supporting offline ASR, agent loop & task UX references, DEX analysis, model catalogs, provider icons, app iconography, and offline diagram/math rendering.

> All project names, logos, and trademarks belong to their respective owners. References indicate source attribution, interoperability, or design inspiration only and imply no endorsement or affiliation. See [Project References](docs/REFERENCES.md) and [Third-Party Notices](docs/THIRD_PARTY_NOTICES.md) for complete license texts.

---

## License

- Nexo's own repository source code is licensed under the **[PolyForm Noncommercial License 1.0.0](LICENSE)** (free for personal learning, academic research, experimentation, and noncommercial use).
- Bundled and referenced third-party open-source components retain their respective original licenses; see [Third-Party Notices](docs/THIRD_PARTY_NOTICES.md) and [Terminal Native Components](docs/TERMINAL_NATIVE.md).

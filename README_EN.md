# Nexo

**Nexo (`io.github.zhh_lgtm.nexo`) is a local-first AI agent workbench for Android 13+ (ARM64).**

It unifies long-horizon single-agent execution, structured multi-agent meeting rooms, 5-layer memory with a local Markdown knowledge base, isolated Plugin 2.0 micro-apps, a rootless Ubuntu PRoot terminal, wireless ADB & isolated accessibility automation, embedded Tailscale (`tsnet`) networking, and an adaptive Liquid Glass Compose UI engine in one standalone application.

[简体中文](README.md) · [English](README_EN.md) · [Project Overview](docs/PROJECT.md) · [References](docs/REFERENCES.md) · [Third-Party Notices](docs/THIRD_PARTY_NOTICES.md) · [GitHub Releases](https://github.com/147258369zhh-lgtm/NEW-NEXUS/releases)

---

## Release & Installation (`v1.0.0`)

- **Latest Stable Version**: `v1.0.0` (`versionCode = 2026120703`)
- **Application ID**: `io.github.zhh_lgtm.nexo` (installable cleanly alongside legacy apps without overwriting)
- **Requirements**: Android 13 (API 33)+ on `arm64-v8a`
- **Download**: Get the signed release APK `Nexo-v1.0.0.apk` from [GitHub Releases](https://github.com/147258369zhh-lgtm/NEW-NEXUS/releases/latest)
- **In-App Updates**: Open **Settings → About, Updates & Diagnostics → Check for updates** to query the latest published GitHub Release and download the verified `Nexo-vX.Y.Z.apk` asset.

---

## Core Capabilities

### 1. Agent Chat & Full-Duplex Voice Input
- **Dynamic Stage & Dual Modes**: Real-time particle stage (gravitational ring, nebula, etc.), floating Liquid Glass composer bar with quick switching between **Chat** and **Full Access** execution modes, reasoning effort controls, and instant model switching.
- **Voice Dictation**: Floating animated dictation capsule with smooth live spectrum bars, pause/resume controls, offline `sherpa-onnx` / Android speech adapters, and TTS playback controls.

### 2. Multi-Agent Meeting Room
- **Stage-Driven Collaboration**: Run multi-phase discussions across specialist agents coordinated by a host, tracked with live stage progress bars and collapsible consensus summaries.
- **Targeted Routing & Action Capture**: Mention specific participants with `@`, expand/collapse detailed cards, and save host summaries straight into the standalone Notepad or convert them into automated scheduled tasks.

### 3. Five-Layer Memory & Local Knowledge Base
- **Structured Memory Layers**: Manages **Long-Term Personal Memory**, **Project Memory**, **Episodic Events**, **Working Experience**, plus a **Conflict Inbox** to review extracted updates before overwriting.
- **Knowledge Graph & Local Reader**: Interactive entity/relationship graph alongside a local knowledge base that converts PDF, DOCX, and web pages into local Markdown chunks and structured micro-tables.
- **Persona, Skill Evolution & Vector Search**: Customizable long-term persona rules, experience-driven Skill refinement suggestions, and on-device embedding retrieval with automatic lexical fallback.

### 4. Prompt Injection & Isolated Extensions (Plugin 2.0 / MCP / Skills)
- **Scoped Prompt Templates**: Configure System, Developer, and pre/post-turn injections scoped by workflow phase with structural validation and import/export.
- **Sandboxed Extensions**: Manage **Skills**, **MCP servers**, **OpenAPI connectors**, and **Plugin 2.0 micro-apps** running inside an isolated `:plugin2` Android sandbox process—never inside the main UI process.

### 5. Device Control, Rootless Linux & Tailscale Networking
- **Unified PolicyEngine**: Enforces identical exposure and execution rules across local runs, app controls, plugins, and inbound A2A tasks—with 4 unconditional confirmation red lines (real financial/payment actions, mass irreversible deletion, unrequested outbound social posting, and private credential/PII egress) plus a durable Pending Approval Inbox.
- **Rootless Ubuntu & Device Automation**: Bundled ARM64 `PRoot + talloc + libandroid-shmem + pty` Linux console, pure-Go static wireless ADB client (`SPAKE2` pairing + TLS), isolated `:accessibility` service, and optional Root/Shizuku execution.
- **Embedded Tailscale (`tsnet`) & Usage Analytics**: Integrated Tailscale mesh worker with in-app browser login flow, encrypted backup & SAF migration, plus run metrics charts and upstream balance tracking.

### 6. Liquid Glass Material Engine & Appearance Studio
- **Adaptive Dual Skins**: Switch between **Liquid Glass** (Clear / Frosted with live `LayerBackdrop` and AGSL edge lens refraction) and **Classic** cards.
- **Fine-Grained Visual Controls**: Independent **Surface-to-Canvas Contrast** adjustment (keeps buttons and foreground surfaces pure while gently dimming/tinting the underlying canvas), pure black OLED mode, custom HEX accent picker, wallpapers, desktop pets, and independent card/composer corner radii.
- **Licensed Bundled Typography**: Built-in OPPO Sans 4.0 and HarmonyOS Sans fonts alongside system fonts with live top-card preview and UI scaling.

---

## Screenshots

<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/Screenshots/01-home-chat.jpg" alt="Home & Chat Stage" /><br />
      <sub><b>Agent Chat Stage</b><br />Dynamic particle core & Glass composer</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/Screenshots/02-meeting-room.jpg" alt="Multi-Agent Meeting Room" /><br />
      <sub><b>Meeting Room</b><br />Multi-phase consensus & expert cards</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/Screenshots/03-settings-models.jpg" alt="Settings & Models" /><br />
      <sub><b>Settings · Models</b><br />Cloud routing, local GGUF/MNN & voice</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/Screenshots/04-memory-learning.jpg" alt="Memory & Knowledge Base" /><br />
      <sub><b>Memory & Learning</b><br />5-layer memory, graph & knowledge base</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="25%">
      <img src="docs/Screenshots/05-prompt-injection.jpg" alt="Prompt Injection" /><br />
      <sub><b>Prompt Injection</b><br />Scoped templates & validation</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/Screenshots/06-extension-center.jpg" alt="Extension Center & Micro-Apps" /><br />
      <sub><b>Extension Center</b><br />Sandboxed Plugin 2.0 micro-apps</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/Screenshots/07-settings-system.jpg" alt="Security, Linux & System" /><br />
      <sub><b>System & Security</b><br />Approvals, Ubuntu, Tailscale & updates</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/Screenshots/08-appearance-glass.jpg" alt="Appearance Studio" /><br />
      <sub><b>Appearance Studio</b><br />Liquid Glass, contrast & fonts</sub>
    </td>
  </tr>
</table>

---

## Architecture Modules

Multi-module Kotlin & Jetpack Compose architecture enforced by Gradle `checkNexoArchitecture` and identity verification:

- `:app`: Application shell, Compose routes & settings, Room databases, services
- `:kernel-api`: Pure Kotlin/JVM core contracts (no Android, Compose, or Room dependencies)
- `:application-api`: Shared application configuration & backup contracts
- `:agent-run`, `:agent-approval`, `:tool-permissions`: Agent execution loop & unified PolicyEngine
- `:agent-model`, `:agent-memory`, `:agent-voice`: Cloud/on-device LLM routing, 5-layer memory, ASR/TTS
- `:agent-android`, `:agent-browser`, `:plugin-runtime`, `:run-metrics`: Device control, browser automation, QuickJS sandbox runtime, metrics/cost aggregation
- `:ui-foundation`, `:ui-chat`, `:ui-metrics`, `:ui-plugins`, `:ui-providers`, `:ui-automation`, `:ui-terminal`, `:ui-capabilities`: Shared theme primitives & modular UI surfaces

---

## Building from Source

- **JDK**: 25
- **Android SDK**: `compileSdk = 37`, `minSdk = 33`, `targetSdk = 37`
- **Python 3**: Identity & brand verification scripts (`scripts/build_embedded_*.py` automatically fetches and verifies pinned Go toolchains when needed)

```powershell
python scripts/verify_nexo_identity.py
.\gradlew.bat --no-configuration-cache checkNexoBaseline :app:lintDebug :app:assembleDebug
.\scripts\build-release.ps1
```

Never commit signing keystores, passwords, or plaintext API credentials.

---

## License & Notices

- Licensed under the **[PolyForm Noncommercial License 1.0.0](LICENSE)**.
- Bundled third-party components retain their original licenses; see [References](docs/REFERENCES.md) and [Third-Party Notices](docs/THIRD_PARTY_NOTICES.md).

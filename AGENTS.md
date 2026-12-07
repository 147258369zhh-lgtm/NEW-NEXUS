# Nexo Repository Instructions

## Git

- Do not run Git operations that change repository state without explicit user authorization. This includes init, remote changes, fetch, pull, branch, merge, rebase, cherry-pick, commit, push, tag, reset, stash and history rewrite.
- Read-only Git inspection is allowed when it is needed to understand the current workspace.
- Never force-push or bypass protected branches.

## Product identity

- The product name is Nexo.
- The Android applicationId is `io.github.zhh_lgtm.nexo` unless the user explicitly changes it.
- Nexo must remain installable beside legacy Eta and must not overwrite Eta.
- Legacy Eta data may only move through an exported, validated, preferably encrypted migration package imported through Android SAF. Never read another application's private data directory as an implicit migration shortcut.

## Architecture gates

- `kernel-api` must remain free of Android, Compose, Room, Miuix and app-module imports.
- UI must not write directly through DAOs, Runtime singletons or host-private databases.
- Third-party plugins must not execute in the UI process.
- Tool exposure and tool execution must use the same permission and effect policy.
- Approval is enforced by the single unified PolicyEngine across local runs, nexo_control, plugins, and A2A inbound, following the user's explicitly selected mode. Under Option B, four hard red lines always require an explicit local confirmation dialog in every mode (including Full Access) and never enter automatic preference learning: (1) real financial, payment, or transfer actions (detected by scene/app/capability/protected-list, never by generic parameter substrings such as budget/price/amount), (2) mass irreversible destruction (bulk media/personal-file deletion, recursive system/public-storage wipes, app uninstall, partition flashing), (3) unsolicited outbound social messaging/posting not explicitly requested by the user in chat, and (4) external egress of private read-only data (passwords/credentials, SMS OTPs, clipboard, contacts, SMS/call logs, bills/orders, precise location) to external URLs, connectors, or social channels. Outside those four hard red lines: Full Access executes local authorized tasks without approval dialogs; Smart Approval uses deterministic local rules plus narrowed real-user click preference evidence (no LLM reviewer call); Manual Approval prompts on all writes, high-risk, and external actions (once or for-this-run). Remote A2A inbound never inherits Full Access and honors per-peer allowlists. Unresolved or timed-out dialogs suspend to WAITING_FOR_APPROVAL in the durable Pending Approval Inbox (0 threads) instead of failing the run. None of these modes bypass Android, Root, account, or website requirements. An agent cannot raise its own permission mode. Explicit task constraints and the user's separate UI-change consent rule remain in force.

## Builds and releases

- Build or package only when the requested work requires it.
- Do not commit signing secrets or plaintext credentials.
- For ordinary changes, run the smallest relevant compile/test pass once after the change is complete. Add broader device testing only when the acceptance criteria require it.
- Do not claim a feature is complete from compilation alone. State the evidence level reached.

## Protected local references

- Treat the legacy Eta checkout and unrelated local projects as read-only references unless the user explicitly asks to modify them.


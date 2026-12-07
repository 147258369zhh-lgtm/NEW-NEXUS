# Nexo Embedded Tailscale (`libnexo_tsnet_exec.so`)

Standalone userspace Tailscale (`tailscale.com/tsnet`) native ARM64 daemon packaged into `jniLibs/arm64-v8a/libnexo_tsnet_exec.so` so Nexo runs cleanly on Android 13–17 without `VpnService` conflicts or W^X violations.

## Features
- Userspace WireGuard + DERP + MagicDNS via `tailscale.com/tsnet`
- Optional custom control plane (`--control-url`) for self-hosted Headscale
- Loopback-only authenticated Control API (`Authorization: Bearer <token>`)
  - `GET /status`
  - `POST /forwards` & `DELETE /forwards?name=...`
  - `POST /config`
  - `POST /logout` & `POST /shutdown`
- Dual loopback proxies:
  - RFC 1928 SOCKS5 CONNECT proxy (`--socks-addr`)
  - HTTP CONNECT + HTTP forward proxy (`--http-addr`) for Android WebView `ProxyController` & HTTP clients
- Android pure-Go DNS bootstrap (`--dns-servers`) so `CGO_ENABLED=0 GOOS=android` resolves control/DERP hosts reliably without `/etc/resolv.conf`.

## Build
Compiled automatically by Gradle task `:app:buildEmbeddedTsnet` via `scripts/build_embedded_tsnet.py` using the pinned Go 1.26.8 toolchain.

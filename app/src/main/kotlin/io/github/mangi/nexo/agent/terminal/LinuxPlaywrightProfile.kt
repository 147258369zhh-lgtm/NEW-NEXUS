package io.github.mangi.nexo.agent.terminal

/** Optional, isolated browser for the catalog's Playwright connector. Accounts stay in the system browser. */
internal object LinuxPlaywrightProfile {
    const val COMMAND = "nexo-playwright-mcp"
    const val PACKAGE = "@playwright/mcp@0.0.86"
    val profile by lazy {
        LinuxPackageProfile(
            id = "playwright_browser",
            markerName = ".nexo-profile-playwright-browser-ready",
            revision = 2,
            specs = run {
                val spec = LinuxPackageSpec(
                    packages = listOf("chromium", "ca-certificates", "fonts-noto-core"),
                    setupScript = """
                        install -d /opt/nexo/playwright /usr/local/bin
                        npm install --prefix /opt/nexo/playwright --ignore-scripts --no-audit --no-fund $PACKAGE
                        cat > /opt/nexo/playwright/smoke.cjs <<'NEXO_PLAYWRIGHT_SMOKE'
                        const { chromium } = require('playwright');
                        (async () => {
                          const browser = await chromium.launch({ executablePath: '/usr/bin/chromium', headless: true, args: ['--no-sandbox', '--disable-dev-shm-usage'], timeout: 25000 });
                          try {
                            const page = await browser.newPage();
                            await page.goto('data:text/html,<title>Nexo</title>', { timeout: 10000 });
                            if (await page.title() !== 'Nexo') throw new Error('Local browser probe failed');
                          } finally { await browser.close(); }
                        })().catch(error => { console.error(error.message); process.exitCode = 1; });
                        NEXO_PLAYWRIGHT_SMOKE
                        timeout 45 node /opt/nexo/playwright/smoke.cjs
                        cat > /usr/local/bin/$COMMAND <<'NEXO_PLAYWRIGHT'
                        #!/bin/sh
                        if [ "${'$'}{1:-}" = --version ]; then
                            exec node /opt/nexo/playwright/node_modules/@playwright/mcp/cli.js --version
                        fi
                        exec node /opt/nexo/playwright/node_modules/@playwright/mcp/cli.js --headless --isolated --no-sandbox --executable-path /usr/bin/chromium
                        NEXO_PLAYWRIGHT
                        chmod 0755 /usr/local/bin/$COMMAND
                    """.trimIndent(),
                    checks = listOf(LinuxPackageCheck(COMMAND, "$COMMAND --version"),
                        LinuxPackageCheck("chromium", "chromium --version")),
                )
                @Suppress("DEPRECATION")
                mapOf(LinuxDistribution.UBUNTU to spec, LinuxDistribution.DEBIAN to spec)
            },
            dependsOn = LinuxPackageProfiles.NODE,
            displayName = "Playwright",
            isLargeDownload = true,
            isOptional = true,
        )
    }
}

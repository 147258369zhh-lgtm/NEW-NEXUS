package io.github.mangi.nexo

internal object AppProcessPolicy {
    fun isPackageSandbox(processName: String, packageName: String): Boolean =
        processName == "$packageName:package_sandbox" || processName.startsWith("$packageName:package_sandbox:")

    fun isPlugin2Sandbox(processName: String, packageName: String): Boolean =
        processName == "$packageName:plugin2_sandbox" || processName.startsWith("$packageName:plugin2_sandbox:")

    fun isAccessibilityProcess(processName: String, packageName: String): Boolean =
        processName == "$packageName:accessibility"

    fun isPluginLoginProcess(processName: String, packageName: String): Boolean =
        processName == "$packageName:plugin_login"

    fun isLightweightIsolatedProcess(processName: String, packageName: String): Boolean =
        isPackageSandbox(processName, packageName) ||
            isPlugin2Sandbox(processName, packageName) ||
            isPluginLoginProcess(processName, packageName) ||
            isAccessibilityProcess(processName, packageName) ||
            processName == "$packageName:gguf" ||
            processName == "$packageName:mnn" ||
            processName == "$packageName:embedding" ||
            processName == "$packageName:litert"

    fun shouldInitializeFullRuntime(processName: String, packageName: String): Boolean =
        processName == packageName
}

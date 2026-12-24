package com.example.luna.common

/**
 * Capability / permission status for a feature module. Modules report this so
 * the shell can degrade gracefully instead of failing hard on restricted
 * devices or missing optional integrations (Shizuku, root, overlay, etc.).
 */
sealed class ModuleStatus {
    object Available : ModuleStatus()
    data class Unavailable(val reason: String) : ModuleStatus()
    data class PermissionRequired(val permission: String) : ModuleStatus()
    data class OptionalIntegrationMissing(val integration: String) : ModuleStatus()
}

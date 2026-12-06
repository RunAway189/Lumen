package dev.odinportal.lumen.core.capability

enum class CapabilityStatus { AVAILABLE, DEGRADED, UNAVAILABLE, UNKNOWN }

data class CapabilityItem(
    val id: String,
    val label: String,
    val status: CapabilityStatus,
    val detail: String,
)

data class CapabilityReport(val deviceLabel: String, val items: List<CapabilityItem>)

interface CapabilityProbe {
    suspend fun probe(): CapabilityReport
}

package dev.fonebrew.domain.runtime

import dev.fonebrew.contracts.execution.ExecutionTargetType
import dev.fonebrew.domain.runtime.termux.TermuxProbe
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Duration
import java.time.Instant

/**
 * The Termux runtime profile as DISCOVERED, with evidence and an expiry. A probe is an observation
 * at a time, never a promise: [termuxProfile] reports READY only while a successful probe is fresh
 * (within [ttl]); afterwards it falls back to NEEDS_SETUP/stale and the caller probes again. Capabilities
 * come from [TermuxProbe.Result] one by one (a half-installed toolchain does not get credit it has
 * not earned) and the architecture is whatever the device reported.
 */
class RuntimeProfileRegistry(
    private val readinessHint: () -> String?,
    private val probe: suspend () -> TermuxProbe.Result?,
    private val health: () -> RuntimeHealth = { RuntimeHealth() },
    private val now: () -> Instant = Instant::now,
    private val ttl: Duration = Duration.ofMinutes(30),
) {
    data class RuntimeHealth(val batteryPercent: Int? = null, val charging: Boolean? = null, val thermalState: RuntimeThermalState = RuntimeThermalState.UNKNOWN)

    private var observedAt: Instant? = null
    private val _profile = MutableStateFlow(setup(readinessHint()))
    val termuxProfile: StateFlow<RuntimeProviderProfile> = _profile.asStateFlow()
    private val _receipt = MutableStateFlow<RuntimeProbeReceipt?>(null)
    val termuxReceipt: StateFlow<RuntimeProbeReceipt?> = _receipt.asStateFlow()

    /** The profile the broker should use NOW: a stale READY becomes NEEDS_SETUP("probe again"). */
    fun current(): RuntimeProviderProfile {
        val p = _profile.value
        val at = observedAt ?: return p
        return if (p.availability == RuntimeAvailability.READY && Duration.between(at, now()) > ttl) p.copy(availability = RuntimeAvailability.NEEDS_SETUP, setupHint = "The last capability check is more than ${ttl.toMinutes()} minutes old; check again before relying on it.") else p
    }

    suspend fun refreshTermux(): RuntimeProviderProfile {
        readinessHint()?.let { _profile.value = setup(it); _receipt.value = null; observedAt = null; return _profile.value }
        val r = probe() ?: run { _profile.value = setup("Termux could not be asked (is allow-external-apps=true set in ~/.termux/termux.properties?)"); _receipt.value = null; observedAt = null; return _profile.value }
        val caps = linkedSetOf<RuntimeCapability>().apply {
            add(RuntimeCapability.SHELL); add(RuntimeCapability.FILE_TRANSFER)
            if (r.ok("git")) add(RuntimeCapability.GIT); if (r.ok("python")) add(RuntimeCapability.PYTHON); if (r.ok("node")) add(RuntimeCapability.NODE)
            if (r.ok("clang")) add(RuntimeCapability.NATIVE_TOOLCHAIN); if (r.ok("jvm")) add(RuntimeCapability.JVM); if (r.ok("gradle")) add(RuntimeCapability.GRADLE)
            if (r.ok("browser")) add(RuntimeCapability.BROWSER_HEADLESS)
            if (r.ok("browser") && r.ok("webdriver") && r.ok("selenium")) add(RuntimeCapability.SELENIUM)
        }
        val kinds = linkedSetOf(RuntimeKind.LINUX_USERSPACE).apply { if (RuntimeCapability.JVM in caps) add(RuntimeKind.JVM); if (RuntimeCapability.BROWSER_HEADLESS in caps) add(RuntimeKind.BROWSER) }
        val arch = r.architecture
        _profile.value = RuntimeProviderProfile(
            providerId = "termux-linux", executionTargetType = ExecutionTargetType.LOCAL_ANDROID, kinds = kinds, capabilities = caps,
            locality = RuntimeLocality.ON_DEVICE, availability = RuntimeAvailability.READY,
            architectures = setOfNotNull(arch, if (arch == "aarch64") "arm64-v8a" else null),
        )
        observedAt = now()
        val h = health()
        _receipt.value = RuntimeProbeReceipt(
            providerId = "termux-linux", observedAtUtc = observedAt!!, runtimeVersion = r.runtimeVersion ?: "unknown", architecture = arch ?: "unknown",
            packageVersions = r.versions.entries.sortedBy { it.key }.map { RuntimePackageVersion(it.key, it.value) },
            freeSpaceBytes = (r.freeBytes ?: 0).coerceAtLeast(0), batteryPercent = h.batteryPercent, charging = h.charging, thermalState = h.thermalState,
            fileOutputChannelVerified = true, androidSdkVerified = false,
        )
        return current()
    }

    fun currentProfiles(): List<RuntimeProviderProfile> = listOf(current())

    private fun setup(hint: String?) = RuntimeProviderProfile(
        providerId = "termux-linux", executionTargetType = ExecutionTargetType.LOCAL_ANDROID,
        kinds = setOf(RuntimeKind.LINUX_USERSPACE), capabilities = emptySet(), locality = RuntimeLocality.ON_DEVICE,
        availability = RuntimeAvailability.NEEDS_SETUP, setupHint = hint ?: "Run the capability check.",
    )
}

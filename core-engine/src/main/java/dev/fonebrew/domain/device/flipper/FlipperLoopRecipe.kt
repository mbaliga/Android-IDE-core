package dev.fonebrew.domain.device.flipper

import kotlinx.coroutines.CancellationException

/** The five steps of the Flipper Loop recipe, in order. */
enum class FlipperLoopStep { BUILD, FETCH, VALIDATE, DEPLOY, LAUNCH }

enum class FlipperLoopStatus { DONE, FAILED, SKIPPED }

data class FlipperLoopStepRecord(val step: FlipperLoopStep, val status: FlipperLoopStatus, val detail: String)

data class FlipperLoopReport(val steps: List<FlipperLoopStepRecord>) {
    val succeeded: Boolean get() = steps.all { it.status == FlipperLoopStatus.DONE }
    val failedStep: FlipperLoopStep? get() = steps.firstOrNull { it.status == FlipperLoopStatus.FAILED }?.step
}

/**
 * build -> fetch -> validate -> deploy -> launch, as one linear Loop recipe over injected ports. Each
 * port does one thing and reports in words; the recipe never skips ahead, never retries, and stops at
 * the first failure, marking every later step SKIPPED so the report cannot read as a pass.
 *
 * - [build] dispatches and waits for the correlated CI run; returns a short description of the run.
 * - [fetch] retrieves the verified `.fap` and the build's pins for that run (the I06/I08 path).
 * - [validate] is host-only: compatibility with the identified device, before anything is written to it.
 * - [withDevice] opens the device lease and RPC session once; [deploy] and [launch] share it.
 * A launch that is accepted but not observed running is reported FAILED, not DONE.
 */
class FlipperLoopRecipe(
    private val build: suspend () -> String,
    private val fetch: suspend () -> FlipperAppPackage,
    private val compatibility: (FlipperAppPackage) -> FlipperCompatibility,
    private val withDevice: suspend (suspend (FlipperDeployer) -> Unit) -> Unit,
) {
    suspend fun run(): FlipperLoopReport {
        val records = mutableListOf<FlipperLoopStepRecord>()
        fun finish(): FlipperLoopReport {
            FlipperLoopStep.entries.drop(records.size).forEach {
                records += FlipperLoopStepRecord(it, FlipperLoopStatus.SKIPPED, "Not run: an earlier step did not complete.")
            }
            return FlipperLoopReport(records.toList())
        }

        suspend fun step(step: FlipperLoopStep, block: suspend () -> String): Boolean = try {
            records += FlipperLoopStepRecord(step, FlipperLoopStatus.DONE, block())
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            records += FlipperLoopStepRecord(step, FlipperLoopStatus.FAILED, failure.message ?: failure::class.simpleName.orEmpty())
            false
        }

        if (!step(FlipperLoopStep.BUILD) { build() }) return finish()
        var app: FlipperAppPackage? = null
        if (!step(FlipperLoopStep.FETCH) { fetch().also { app = it }.let { "Fetched ${it.fileName} (${it.bytes.size} bytes, SHA-256 ${it.sha256.take(12)}...)" } }) return finish()
        val fap = app!!
        if (!step(FlipperLoopStep.VALIDATE) {
                when (val verdict = compatibility(fap)) {
                    FlipperCompatibility.Compatible -> "Compatible with the attached Flipper."
                    is FlipperCompatibility.Incompatible -> throw FlipperDeployException(verdict.reasons.joinToString(" "))
                }
            }
        ) return finish()

        var deployed = false
        try {
            withDevice { deployer ->
                val path = deployer.stage(fap)
                deployed = true
                records += FlipperLoopStepRecord(FlipperLoopStep.DEPLOY, FlipperLoopStatus.DONE, "Staged and verified at $path.")
                when (val launch = deployer.launch(fap)) {
                    FlipperLaunch.Running -> records += FlipperLoopStepRecord(FlipperLoopStep.LAUNCH, FlipperLoopStatus.DONE, "The app was observed running.")
                    is FlipperLaunch.ExitedImmediately -> records += FlipperLoopStepRecord(
                        FlipperLoopStep.LAUNCH, FlipperLoopStatus.FAILED,
                        "The app started but was not running when checked." + (launch.error?.let { " Device error ${it.code}: ${it.text}" } ?: ""),
                    )
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            val step = if (deployed) FlipperLoopStep.LAUNCH else FlipperLoopStep.DEPLOY
            if (records.none { it.step == step }) {
                records += FlipperLoopStepRecord(step, FlipperLoopStatus.FAILED, failure.message ?: failure::class.simpleName.orEmpty())
            }
        }
        return finish()
    }
}

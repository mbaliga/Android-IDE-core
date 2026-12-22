package dev.fonebrew.data.device

import android.content.Context
import android.hardware.usb.UsbDevice
import dev.fonebrew.data.terminal.SessionBackend
import dev.fonebrew.data.terminal.SessionIo
import dev.fonebrew.domain.device.flipper.FlipperAttachment
import dev.fonebrew.domain.device.flipper.FlipperConsole
import dev.fonebrew.domain.device.flipper.FlipperDeployException
import dev.fonebrew.domain.device.flipper.FlipperDeployer
import dev.fonebrew.domain.device.flipper.FlipperIdentity
import dev.fonebrew.domain.device.flipper.FlipperLease
import dev.fonebrew.domain.device.flipper.FlipperOperation
import dev.fonebrew.domain.device.flipper.FlipperUpdater
import dev.fonebrew.domain.device.flipper.FlipperUsbDescriptor
import dev.fonebrew.domain.device.flipper.rpc.FlipperRpcSession
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Android glue for the Flipper (H02/H06/H07): finds an attached Flipper, holds the ONE lease for the
 * device, opens the permissioned CDC link, identifies the device on that same link, and hands the
 * identified link to the console, deployer or updater. All decisions live in `domain/device/flipper`;
 * this class only sequences them. Owner-verified only: no Flipper or USB host exists in the build
 * environment, so none of this has run.
 */
internal class FlipperDeviceService(context: Context) {
    private val host = AndroidUsbHost(context)
    private val leases = ConcurrentHashMap<String, FlipperLease>()

    /** Normal-mode Flipper candidates. Both STM32 IDs are shared, so this is a shortlist, not an identification. */
    fun candidates(): List<UsbDevice> =
        host.attached().filter { it.flipperDescriptor().mode == FlipperUsbDescriptor.Mode.NORMAL_CANDIDATE }

    private fun lease(device: UsbDevice) = leases.getOrPut("${device.deviceName}:${device.deviceId}") { FlipperLease() }

    private fun single(): UsbDevice {
        val found = candidates()
        if (found.isEmpty()) throw IOException("No Flipper is attached over USB.")
        return found.singleOrNull() ?: throw IOException("More than one Flipper-like USB device is attached; unplug all but one.")
    }

    /** One lease, one link, identity read on that link. [block] runs with the lease held. */
    private suspend fun <T> identified(
        device: UsbDevice,
        holder: String,
        block: suspend (FlipperAttachment, FlipperIdentity, CdcUsbSerialLink) -> T,
    ): T = lease(device).hold(holder) {
        host.withCdcLink(device) { link ->
            val attachment = FlipperAttachment(device.flipperDescriptor()) { host.isStillAttached(device) }
            block(attachment, attachment.identify(link), link)
        }
    }

    /** Pairing: stage/launch/stop/read errors inside one RPC session. */
    suspend fun <T> withDeployer(holder: String = "app deployment", block: suspend (FlipperDeployer, FlipperIdentity) -> T): T =
        identified(single(), holder) { attachment, identity, link ->
            if (!attachment.allows(identity, FlipperOperation.RPC_INSPECTION)) {
                throw FlipperDeployException("This device is not a verified Flipper on firmware 1.5.1 / RPC 0.25, so no RPC session is opened.")
            }
            FlipperRpcSession.use(link) { rpc -> block(FlipperDeployer(attachment, identity, rpc), identity) }
        }

    suspend fun <T> withUpdater(block: suspend (FlipperUpdater, FlipperAttachment) -> T): T =
        identified(single(), "firmware update") { attachment, identity, link ->
            if (!attachment.allows(identity, FlipperOperation.FIRMWARE_UPDATE)) {
                throw FlipperDeployException("A firmware update needs a verified Flipper on firmware 1.5.1 / RPC 0.25.")
            }
            FlipperRpcSession.use(link) { rpc -> block(FlipperUpdater(attachment, identity, rpc), attachment) }
        }

    /** Re-identify after the reboot an update causes. Null when nothing readable is attached yet. */
    suspend fun reidentify(): FlipperIdentity? = try {
        identified(single(), "post-update verification") { _, identity, _ -> identity }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: IOException) {
        null
    } catch (_: FlipperLease.Busy) {
        null
    }

    /**
     * A [SessionBackend] over the Flipper's CLI for the existing terminal. The USB scope has to outlive
     * this call, so it lives in a job on [scope] and ends when the console ends or the backend is closed.
     */
    suspend fun openConsole(scope: CoroutineScope, io: SessionIo): SessionBackend {
        val device = single()
        val lease = lease(device)
        lease.heldBy?.let { throw FlipperLease.Busy(it) }
        val ready = CompletableDeferred<FlipperConsole>()
        val ended = CompletableDeferred<Unit>()
        val job: Job = scope.launch {
            try {
                host.withCdcLink(device) { link ->
                    val attachment = FlipperAttachment(device.flipperDescriptor()) { host.isStillAttached(device) }
                    val identity = attachment.identify(link)
                    val console = FlipperConsole.open(
                        attachment, identity, link, lease, this,
                        onOutput = { chunk -> io.onOutput(chunk.bytes, chunk.bytes.size) },
                        onEnded = { _ -> io.onExit(null); ended.complete(Unit) },
                    )
                    ready.complete(console)
                    ended.await()
                }
            } catch (cancelled: CancellationException) {
                ready.completeExceptionally(cancelled)
                throw cancelled
            } catch (failure: Throwable) {
                ready.completeExceptionally(failure)
            }
        }
        val console = ready.await()
        return object : SessionBackend {
            override suspend fun write(bytes: ByteArray) = console.send(bytes.decodeToString())
            override suspend fun resize(rows: Int, cols: Int) = console.resize(rows, cols)
            override fun close() { scope.launch { console.close(); job.join() } }
        }
    }
}

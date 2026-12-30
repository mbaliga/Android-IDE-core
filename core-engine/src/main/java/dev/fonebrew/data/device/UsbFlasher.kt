package dev.fonebrew.data.device

import android.content.Context
import android.hardware.usb.UsbDevice
import android.net.Uri
import dev.fonebrew.contracts.devices.BoardRef
import dev.fonebrew.contracts.devices.CatalogRef
import dev.fonebrew.domain.device.broker.WrongBoardPreflight
import dev.fonebrew.domain.device.usb.AvrPart
import dev.fonebrew.domain.device.usb.AvrParts
import dev.fonebrew.domain.device.usb.BootloaderProtocol
import dev.fonebrew.domain.device.usb.IntelHex
import dev.fonebrew.domain.device.usb.Stk500
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Direct-USB flashing (agentic-ide #4): discover attached boards, get USB permission, identify what
 * is actually on the other end of the cable, and only then flash a host-built `.hex` over
 * [CdcUsbSerialLink] using the **tested** STK500v1 protocol. Compilation does NOT happen on the
 * phone — the `.hex` comes from `arduino-cli`/CI (e.g. the Devices → Arduino-via-Pi flow, or a CI
 * build artifact).
 *
 * **What this can actually flash, precisely:** a board that both enumerates as USB-CDC *and* runs
 * an STK500v1 bootloader — in practice a genuine Uno R3 and its optiboot siblings. Not a
 * Micro/Leonardo/Pro Micro (32u4, AVR109/Caterina), not a Mega (STK500v2), not an ESP (esptool ROM
 * protocol), and not a CH340/CP210x/FTDI board of any kind (no CDC interface to claim).
 * [AvrParts] is the table; [flash] refuses the rest by name rather than by timeout.
 *
 * Physical USB behavior is pending owner verification.
 */
class UsbFlasher(private val context: Context) {

    private val usb = AndroidUsbHost(context)

    data class Board(val device: UsbDevice, val label: String, val cdc: Boolean)

    /** Attached USB devices, flagged for whether they expose a CDC transport. */
    fun attached(): List<Board> = usb.attached().map {
        Board(it, "${it.productName ?: it.deviceName} (${"%04X".format(it.vendorId)}:${"%04X".format(it.productId)})", CdcUsbSerialLink.isCdc(it))
    }

    fun hasPermission(device: UsbDevice): Boolean = usb.hasPermission(device)

    suspend fun requestPermission(device: UsbDevice): Boolean = usb.requestPermission(device)

    /**
     * The connected board is flashable and is a real part, but it is not the part the `.hex` was
     * said to be built for. Carried as a typed failure rather than a message so the UI can offer a
     * deliberate override — "I know what this board is" — instead of either silently proceeding or
     * making the mismatch unrecoverable. Nothing has been written when this is thrown.
     */
    class BoardMismatch(val found: AvrPart, val expected: AvrPart) :
        Exception("This is a ${found.name}, but the .hex was marked as being for a ${expected.name}. Nothing was written.")

    /**
     * Read a `.hex` the user picked through SAF (`ActivityResultContracts.OpenDocument`).
     *
     * This exists because the panel's only input used to be a typed absolute path read with
     * `java.io.File(path).readText()` — and the app declares no storage permission in any manifest,
     * so on minSdk 31 that could only ever read the app's own sandbox. A `.hex` sitting in
     * `/sdcard/Download`, which is where a file arrives from a browser or a chat app, failed with
     * EACCES surfaced as a bare "can't read .hex". SAF hands back a grant for exactly the one file
     * the user chose, which is the right amount of access for a local-first app to ask for; a broad
     * storage permission would not be.
     */
    suspend fun readHex(uri: Uri): Result<String> = runCatching {
        withContext(Dispatchers.IO) {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("That file couldn't be opened.")
            val text = bytes.toString(Charsets.UTF_8)
            // Cheap shape check so picking the .bin/.elf/.zip sitting next to the .hex says so,
            // rather than failing later inside the parser with "record must start with ':'".
            val firstRecord = text.lineSequence().firstOrNull { it.isNotBlank() }?.trimStart()
            require(firstRecord?.startsWith(":") == true) {
                "That isn't a .hex file. Pick the .hex from your build; " +
                    "the .bin, .elf or .zip beside it won't work here."
            }
            text
        }
    }

    /**
     * Parse [hexText], open the board, **identify it**, then flash and close. Streams progress.
     *
     * The identify step is the point. Before it, [flash] opened a cable, synced, and wrote flash
     * pages to whatever answered — [Stk500.readSignature] existed and was tested, but its only
     * caller in the whole repo was its own unit test. So the flasher's "verification" was
     * verify-by-protocol-acks: the board acknowledged the frames it was sent, which says nothing at
     * all about whether it was the right board or whether the image fits its flash. Now the
     * signature is read first — a top-level STK500 command, before ENTER_PROGMODE, so nothing has
     * been erased at the point any of these refusals fire — and the part it names decides three
     * things the old path guessed at:
     *
     *  - **can we flash this at all** — an unknown signature, or a known part whose bootloader is
     *    AVR109/STK500v2, is refused by name instead of failing somewhere mid-write;
     *  - **is it the right board** — [expectedPart] (what the user says the `.hex` is for) is
     *    compared through [WrongBoardPreflight], the spec's own wrong-board matcher, and a mismatch
     *    needs [allowBoardMismatch] to proceed;
     *  - **the page size** — was hard-coded 128 (the atmega328 SPM page). Correct for a 328P and
     *    wrong for anything else; it now comes from the identified part, alongside a flash-size
     *    check the old path did not make at all.
     *
     * Physical flashing is pending owner verification.
     */
    suspend fun flash(
        device: UsbDevice,
        hexText: String,
        expectedPart: AvrPart? = null,
        allowBoardMismatch: Boolean = false,
        onProgress: (String) -> Unit,
    ): Result<Unit> = runCatching {
        onProgress("Reading the file")
        val image = IntelHex.parse(hexText)
        require(image.size > 0) { "That .hex file is empty." }
        usb.withCdcLink(device) { link ->
            onProgress("Waking the board")
            val stk = Stk500(link)
            stk.connect()

            onProgress("Asking the board what it is")
            val signature = stk.readSignature()
            val part = AvrParts.bySignature(signature)
                ?: error(
                    "The board says it is ${AvrParts.signatureHex(signature)}, which Fonebrew " +
                        "doesn't know. Nothing was written.",
                )
            if (part.protocol != BootloaderProtocol.STK500V1) {
                error(
                    "That's a ${part.name}, which takes files in a way Fonebrew " +
                        "can't send (${part.protocol.name}). Nothing was written.",
                )
            }
            if (expectedPart != null && !partMatches(found = part, expected = expectedPart)) {
                if (!allowBoardMismatch) throw BoardMismatch(found = part, expected = expectedPart)
                onProgress("Writing a file for a ${expectedPart.name} to a ${part.name}, as you asked")
            }
            // The image's own top address, not just its length: a .hex based high in flash still
            // has to land inside the part. The boot section isn't modelled here on purpose —
            // refusing images that reach it would also refuse a deliberate bootloader write.
            val topAddress = image.baseAddress + image.size
            require(topAddress <= part.flashBytes) {
                "This file needs $topAddress bytes and a ${part.name} has ${part.flashBytes}. " +
                    "It was probably built for another board. Nothing was written."
            }

            val pages = IntelHex.pages(image, pageSize = part.flashPageSize)
            onProgress("Writing ${image.size} bytes to the ${part.name}")
            stk.program(pages)
            onProgress("Sent. The ${part.name} took all ${image.size} bytes. They weren't read back to check them.")
        }
    }.onFailure { if (it is CancellationException) throw it }

    /**
     * Runs the expected-vs-found check through [WrongBoardPreflight] — the JVM-tested matcher
     * `DEVICE_STATE_AND_SAFETY_SPEC.md` §4 step 3 specifies — rather than restating the rule here.
     * It had zero callers before this one.
     *
     * Both [BoardRef]s are deliberately `UNCATALOGED`, which makes the matcher fall back to its
     * documented `displayName` comparison. That is the honest shape for this path: an AVR signature
     * identifies the **chip**, so an Uno, a Nano and a Pro Mini are all "ATmega328P" and genuinely
     * indistinguishable over the wire — there is no catalog id to compare and inventing one would
     * be fabricating identity the hardware never gave us. The check therefore catches the
     * destructive confusions (a 32u4 board, a 328P image aimed at a 168's 16 KB) and not cosmetic
     * ones. A future call site that *does* hold a real catalog id — e.g. an `arduino-cli` FQBN
     * coming out of the Arduino-via-Pi flow — gets the stronger `(catalogRef, catalogId)` match
     * from the same function, for free.
     */
    private fun partMatches(found: AvrPart, expected: AvrPart): Boolean =
        WrongBoardPreflight.isCompatible(
            BoardRef(CatalogRef.UNCATALOGED, found.name),
            listOf(BoardRef(CatalogRef.UNCATALOGED, expected.name)),
        )
}

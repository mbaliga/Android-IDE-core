package dev.fonebrew.data.device

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import dev.fonebrew.domain.device.usb.SerialLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Android USB-CDC/ACM byte transport. Protocol probing and programming are caller decisions. */
class CdcUsbSerialLink private constructor(private val transport: CdcSerialTransport) : SerialLink {
    override suspend fun write(bytes: ByteArray) = withContext(Dispatchers.IO) { transport.write(bytes) }

    override suspend fun read(n: Int): ByteArray = withContext(Dispatchers.IO) { transport.read(n) }

    override suspend fun read(n: Int, timeoutMs: Long): ByteArray = withContext(Dispatchers.IO) { transport.read(n, timeoutMs) }

    override suspend fun drain() = withContext(Dispatchers.IO) { transport.drain() }

    override suspend fun setDtr(asserted: Boolean) = withContext(Dispatchers.IO) { transport.setDtr(asserted) }

    fun close() = transport.close()

    private data class Endpoints(
        val control: UsbInterface,
        val data: UsbInterface,
        val input: UsbEndpoint,
        val output: UsbEndpoint,
    )

    companion object {
        fun isCdc(device: UsbDevice): Boolean = endpoints(device) != null

        internal fun open(manager: UsbManager, device: UsbDevice, baud: Int): CdcUsbSerialLink? {
            val ports = endpoints(device) ?: return null
            val connection = manager.openDevice(device) ?: return null
            val usb = object : CdcConnection {
                override val readPacketSize = ports.input.maxPacketSize
                override val writePacketSize = ports.output.maxPacketSize

                override fun claim(interfaceId: Int): Boolean = connection.claimInterface(interfaceFor(interfaceId), true)

                override fun release(interfaceId: Int) {
                    connection.releaseInterface(interfaceFor(interfaceId))
                }

                override fun control(request: Int, value: Int, interfaceId: Int, data: ByteArray?, timeoutMs: Int): Int =
                    connection.controlTransfer(0x21, request, value, interfaceId, data, data?.size ?: 0, timeoutMs)

                override fun read(buffer: ByteArray, timeoutMs: Int): Int =
                    connection.bulkTransfer(ports.input, buffer, buffer.size, timeoutMs)

                override fun write(buffer: ByteArray, offset: Int, length: Int, timeoutMs: Int): Int =
                    connection.bulkTransfer(ports.output, buffer, offset, length, timeoutMs)

                override fun close() = connection.close()

                private fun interfaceFor(id: Int) = if (id == ports.control.id) ports.control else ports.data
            }
            return CdcUsbSerialLink(CdcSerialTransport.open(usb, ports.control.id, ports.data.id, baud))
        }

        private fun endpoints(device: UsbDevice): Endpoints? {
            val interfaces = (0 until device.interfaceCount).map(device::getInterface)
            for (data in interfaces) {
                if (data.interfaceClass != UsbConstants.USB_CLASS_CDC_DATA) continue
                val control = interfaces.lastOrNull {
                    it.interfaceClass == UsbConstants.USB_CLASS_COMM && it.id < data.id
                } ?: continue
                val bulk = (0 until data.endpointCount).map(data::getEndpoint)
                    .filter { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK && it.maxPacketSize > 0 }
                val input = bulk.firstOrNull { it.direction == UsbConstants.USB_DIR_IN } ?: continue
                val output = bulk.firstOrNull { it.direction == UsbConstants.USB_DIR_OUT } ?: continue
                return Endpoints(control, data, input, output)
            }
            return null
        }
    }
}

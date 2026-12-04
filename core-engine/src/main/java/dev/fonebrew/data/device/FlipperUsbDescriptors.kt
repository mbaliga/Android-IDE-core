package dev.fonebrew.data.device

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import dev.fonebrew.domain.device.flipper.FlipperUsbDescriptor

internal fun UsbDevice.flipperDescriptor(): FlipperUsbDescriptor {
    val interfaces = (0 until interfaceCount).map(::getInterface)
    return FlipperUsbDescriptor(
        vendorId = vendorId,
        productId = productId,
        manufacturer = manufacturerName,
        hasCdcAcm = CdcUsbSerialLink.isCdc(this) && interfaces.any {
            it.interfaceClass == UsbConstants.USB_CLASS_COMM && it.interfaceSubclass == 2
        },
        hasDfuMode = interfaces.any {
            it.interfaceClass == UsbConstants.USB_CLASS_APP_SPEC && it.interfaceSubclass == 1 &&
                it.interfaceProtocol == 2
        },
    )
}

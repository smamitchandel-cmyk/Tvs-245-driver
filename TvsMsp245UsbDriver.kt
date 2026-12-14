package com.tvse.msp245.driver

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Color
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset

/**
 * Android USB Host (OTG) ESC/P Driver for TVS MSP 245 Star (9-Pin, 136-Column Dot Matrix Printer).
 *
 * Emulation: Epson ESC/P (9-pin)
 * Interface: USB 2.0 via Android USB OTG (USB Printer Class 7)
 */
class TvsMsp245UsbDriver(private val context: Context) {

    companion object {
        const val ACTION_USB_PERMISSION = "com.tvse.msp245.driver.USB_PERMISSION"
        private const val USB_TRANSFER_TIMEOUT_MS = 5000
        private const val CHUNK_SIZE_BYTES = 4096

        // ESC/P Control Codes (9-Pin Epson Standard)
        val CMD_INIT = byteArrayOf(0x1B, 0x40)                  // ESC @ (Reset printer)
        val CMD_DRAFT_MODE = byteArrayOf(0x1B, 0x78, 0x00)      // ESC x 0 (Draft)
        val CMD_NLQ_MODE = byteArrayOf(0x1B, 0x78, 0x01)        // ESC x 1 (Near Letter Quality)
        val CMD_10_CPI = byteArrayOf(0x1B, 0x50)                // ESC P (10 CPI - 136 cols)
        val CMD_12_CPI = byteArrayOf(0x1B, 0x4D)                // ESC M (12 CPI - 163 cols)
        val CMD_15_CPI = byteArrayOf(0x1B, 0x67)                // ESC g (15 CPI - 204 cols)
        val CMD_CONDENSED_ON = byteArrayOf(0x0F)                // SI (17.1/20 CPI condensed)
        val CMD_CONDENSED_OFF = byteArrayOf(0x12)               // DC2 (Cancel condensed)
        val CMD_BOLD_ON = byteArrayOf(0x1B, 0x45)               // ESC E
        val CMD_BOLD_OFF = byteArrayOf(0x1B, 0x46)              // ESC F
        val CMD_UNDERLINE_ON = byteArrayOf(0x1B, 0x2D, 0x01)    // ESC - 1
        val CMD_UNDERLINE_OFF = byteArrayOf(0x1B, 0x2D, 0x00)   // ESC - 0
        val CMD_LINE_SPACING_1_6 = byteArrayOf(0x1B, 0x32)      // ESC 2 (Default 1/6 inch)
        val CMD_LINE_SPACING_1_8 = byteArrayOf(0x1B, 0x30)      // ESC 0 (1/8 inch)
        val CMD_FORM_FEED = byteArrayOf(0x0C)                   // FF (Eject / Next page)
        val CMD_CRLF = byteArrayOf(0x0D, 0x0A)                  // CR + LF
    }

    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
    private var connection: UsbDeviceConnection? = null
    private var printerInterface: UsbInterface? = null
    private var outEndpoint: UsbEndpoint? = null
    private var connectedDevice: UsbDevice? = null

    /**
     * Finds connected USB printers (USB Class 7).
     */
    fun findPrinterDevices(): List<UsbDevice> {
        val result = mutableListOf<UsbDevice>()
        for (device in usbManager.deviceList.values) {
            if (hasPrinterInterface(device)) {
                result.add(device)
            }
        }
        return result
    }

    private fun hasPrinterInterface(device: UsbDevice): Boolean {
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            if (intf.interfaceClass == UsbConstants.USB_CLASS_PRINTER) {
                return true
            }
        }
        return false
    }

    fun hasPermission(device: UsbDevice): Boolean = usbManager.hasPermission(device)

    /**
     * Requests runtime USB OTG permission from the user.
     */
    fun requestPermission(device: UsbDevice, onResult: (Boolean) -> Unit) {
        if (usbManager.hasPermission(device)) {
            onResult(true)
            return
        }

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (intent.action == ACTION_USB_PERMISSION) {
                    try {
                        context.unregisterReceiver(this)
                    } catch (_: IllegalArgumentException) {
                    }
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    onResult(granted)
                }
            }
        }

        val filter = IntentFilter(ACTION_USB_PERMISSION)
        ContextCompat.registerReceiver(
            context,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        val explicitIntent = Intent(ACTION_USB_PERMISSION).apply {
            setPackage(context.packageName)
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pendingIntent = PendingIntent.getBroadcast(context, 0, explicitIntent, flags)
        usbManager.requestPermission(device, pendingIntent)
    }

    /**
     * Opens USB connection and claims the printer interface + Bulk OUT endpoint.
     */
    fun connect(device: UsbDevice): Boolean {
        disconnect()
        if (!usbManager.hasPermission(device)) return false

        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            if (intf.interfaceClass == UsbConstants.USB_CLASS_PRINTER || device.interfaceCount == 1) {
                for (e in 0 until intf.endpointCount) {
                    val ep = intf.getEndpoint(e)
                    if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK &&
                        ep.direction == UsbConstants.USB_DIR_OUT
                    ) {
                        val conn = usbManager.openDevice(device) ?: return false
                        if (!conn.claimInterface(intf, true)) {
                            conn.close()
                            return false
                        }
                        connection = conn
                        printerInterface = intf
                        outEndpoint = ep
                        connectedDevice = device
                        return true
                    }
                }
            }
        }
        return false
    }

    fun isConnected(): Boolean = connection != null && outEndpoint != null

    fun disconnect() {
        try {
            printerInterface?.let { connection?.releaseInterface(it) }
            connection?.close()
        } catch (_: Exception) {
        } finally {
            connection = null
            printerInterface = null
            outEndpoint = null
            connectedDevice = null
        }
    }

    /**
     * Sends raw ESC/P bytes to the TVS MSP 245 Star in safe chunks.
     */
    fun writeRaw(data: ByteArray): Boolean {
        val conn = connection ?: return false
        val ep = outEndpoint ?: return false

        var offset = 0
        while (offset < data.size) {
            val len = minOf(CHUNK_SIZE_BYTES, data.size - offset)
            val chunk = data.copyOfRange(offset, offset + len)
            val transferred = conn.bulkTransfer(ep, chunk, chunk.size, USB_TRANSFER_TIMEOUT_MS)
            if (transferred < 0) {
                return false
            }
            offset += transferred
        }
        return true
    }

    /**
     * Prints plain text (ASCII / CP437) with optional condensed 136-column mode and form feed.
     */
    fun printText(
        text: String,
        condensed: Boolean = false,
        nlq: Boolean = false,
        formFeedAtEnd: Boolean = true,
        charset: Charset = Charsets.US_ASCII
    ): Boolean {
        val out = ByteArrayOutputStream()
        out.write(CMD_INIT)
        out.write(if (nlq) CMD_NLQ_MODE else CMD_DRAFT_MODE)
        out.write(if (condensed) CMD_CONDENSED_ON else CMD_10_CPI)

        val normalized = text.replace("\r\n", "\n").replace("\n", "\r\n")
        out.write(normalized.toByteArray(charset))
        out.write(CMD_CRLF)

        if (condensed) out.write(CMD_CONDENSED_OFF)
        if (formFeedAtEnd) out.write(CMD_FORM_FEED)

        return writeRaw(out.toByteArray())
    }

    /**
     * Converts an Android Bitmap (e.g., rendered PDF page, logo, invoice) into
     * 9-pin Epson ESC/P 8-dot single-density bit-image commands (ESC * 0).
     *
     * Max width for 136-column @ 60 DPI = ~816 dots (13.6 inches * 60 dpi).
     */
    fun printBitmap9Pin(
        bitmap: Bitmap,
        threshold: Int = 160,
        formFeedAtEnd: Boolean = true
    ): Boolean {
        val width = minOf(bitmap.width, 816)
        val height = bitmap.height
        val out = ByteArrayOutputStream()

        out.write(CMD_INIT)
        // Set line spacing to 24/216 inch (= 8/72 inch, exact height of 8 vertical pins)
        out.write(byteArrayOf(0x1B, 0x33, 24))

        val nL = (width and 0xFF).toByte()
        val nH = ((width shr 8) and 0xFF).toByte()

        var y = 0
        while (y < height) {
            var hasBlack = false
            val bandBytes = ByteArray(width)

            for (x in 0 until width) {
                var slice = 0
                for (bit in 0 until 8) {
                    val py = y + bit
                    if (py < height) {
                        val pixel = bitmap.getPixel(x, py)
                        val alpha = Color.alpha(pixel)
                        if (alpha > 128) {
                            val lum = (Color.red(pixel) * 299 +
                                Color.green(pixel) * 587 +
                                Color.blue(pixel) * 114) / 1000
                            if (lum < threshold) {
                                slice = slice or (1 shl (7 - bit))
                                hasBlack = true
                            }
                        }
                    }
                }
                bandBytes[x] = slice.toByte()
            }

            if (hasBlack) {
                // ESC * 0 nL nH (8-dot single-density 60 DPI graphics)
                out.write(byteArrayOf(0x1B, 0x2A, 0x00, nL, nH))
                out.write(bandBytes)
            }
            out.write(CMD_CRLF)
            y += 8
        }

        out.write(CMD_LINE_SPACING_1_6)
        if (formFeedAtEnd) out.write(CMD_FORM_FEED)

        return writeRaw(out.toByteArray())
    }
}

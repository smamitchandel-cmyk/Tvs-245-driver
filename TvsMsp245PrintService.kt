package com.tvse.msp245.driver

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.print.PrintAttributes
import android.print.PrintJobInfo
import android.print.PrinterCapabilitiesInfo
import android.print.PrinterId
import android.print.PrinterInfo
import android.printservice.PrintJob
import android.printservice.PrintService
import android.printservice.PrinterDiscoverySession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Android System PrintService for TVS MSP 245 Star (9-Pin Dot Matrix).
 * Registers the printer in Android's native Print Dialog so any app (PDF, Chrome, Billing)
 * can print directly over USB OTG using 9-pin ESC/P bit-image rasterization.
 */
class TvsMsp245PrintService : PrintService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var driver: TvsMsp245UsbDriver

    override fun onCreate() {
        super.onCreate()
        driver = TvsMsp245UsbDriver(applicationContext)
    }

    override fun onDestroy() {
        serviceScope.cancel()
        driver.disconnect()
        super.onDestroy()
    }

    override fun onCreatePrinterDiscoverySession(): PrinterDiscoverySession {
        return object : PrinterDiscoverySession() {
            override fun onStartPrinterDiscovery(priorityList: MutableList<PrinterId>) {
                val devices = driver.findPrinterDevices()
                val printers = devices.mapIndexed { idx, usbDevice ->
                    val printerId = generatePrinterId("tvs_msp245_${usbDevice.deviceId}_$idx")
                    val name = usbDevice.productName ?: "TVS MSP 245 Star (USB)"
                    val caps = PrinterCapabilitiesInfo.Builder(printerId)
                        .addMediaSize(PrintAttributes.MediaSize.ISO_A4, true)
                        .addMediaSize(PrintAttributes.MediaSize.NA_LETTER, false)
                        .addResolution(
                            PrintAttributes.Resolution("escp_60x72", "9-Pin Draft (60x72 dpi)", 60, 72),
                            true
                        )
                        .setColorModes(
                            PrintAttributes.COLOR_MODE_MONOCHROME,
                            PrintAttributes.COLOR_MODE_MONOCHROME
                        )
                        .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                        .build()

                    PrinterInfo.Builder(printerId, name, PrinterInfo.STATUS_IDLE)
                        .setCapabilities(caps)
                        .setDescription("TVS 9-Pin Dot Matrix (ESC/P USB OTG)")
                        .build()
                }
                if (printers.isNotEmpty()) {
                    addPrinters(printers)
                }
            }

            override fun onStopPrinterDiscovery() {}
            override fun onValidatePrinters(printerIds: MutableList<PrinterId>) {}
            override fun onStartPrinterStateTracking(printerId: PrinterId) {}
            override fun onStopPrinterStateTracking(printerId: PrinterId) {}
            override fun onDestroy() {}
        }
    }

    override fun onRequestCancelPrintJob(printJob: PrintJob) {
        printJob.cancel()
    }

    override fun onPrintJobQueued(printJob: PrintJob) {
        if (printJob.info.state == PrintJobInfo.STATE_QUEUED) {
            printJob.start()
        }

        val docData = printJob.document.data ?: run {
            printJob.fail("No print document data")
            return
        }

        serviceScope.launch {
            try {
                val devices = driver.findPrinterDevices()
                val targetDevice = devices.firstOrNull()
                if (targetDevice == null) {
                    printJob.fail("TVS MSP 245 printer USB OTG se connected nahi hai")
                    return@launch
                }

                if (!driver.hasPermission(targetDevice)) {
                    printJob.fail("USB permission nahi mili. App khol kar USB permission allow karein.")
                    return@launch
                }

                if (!driver.connect(targetDevice)) {
                    printJob.fail("USB printer interface connect nahi ho paya")
                    return@launch
                }

                renderAndPrintPdf(docData)
                driver.disconnect()
                printJob.complete()
            } catch (e: Exception) {
                driver.disconnect()
                printJob.fail("Print error: ${e.message}")
            }
        }
    }

    private fun renderAndPrintPdf(pfd: ParcelFileDescriptor) {
        PdfRenderer(pfd).use { renderer ->
            for (pageIndex in 0 until renderer.pageCount) {
                renderer.openPage(pageIndex).use { page ->
                    // Scale page to 480 px width (8 inches @ 60 dpi) or up to 816 px (13.6 inches)
                    val targetWidth = 480
                    val scale = targetWidth.toFloat() / page.width.toFloat()
                    val targetHeight = (page.height * scale).toInt().coerceAtLeast(1)

                    val bitmap = Bitmap.createBitmap(
                        targetWidth,
                        targetHeight,
                        Bitmap.Config.ARGB_8888
                    )
                    val canvas = Canvas(bitmap)
                    canvas.drawColor(Color.WHITE)

                    page.render(
                        bitmap,
                        null,
                        null,
                        PdfRenderer.Page.RENDER_MODE_FOR_PRINT
                    )

                    driver.printBitmap9Pin(
                        bitmap = bitmap,
                        threshold = 170,
                        formFeedAtEnd = true
                    )
                    bitmap.recycle()
                }
            }
        }
    }
}

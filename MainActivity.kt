package com.tvse.msp245.driver

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var driver: TvsMsp245UsbDriver
    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        driver = TvsMsp245UsbDriver(this)

        val padding = (20 * resources.displayMetrics.density).toInt()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }

        val title = TextView(this).apply {
            text = "TVS MSP 245 Star (9-Pin) Driver"
            textSize = 20f
        }

        statusText = TextView(this).apply {
            text = "Printer ko USB OTG cable se connect karein."
            textSize = 15f
            setPadding(0, padding / 2, 0, padding)
        }

        val btnConnect = Button(this).apply {
            text = "1. Connect & Allow USB Permission"
            setOnClickListener { connectPrinter() }
        }

        val btnTestPrint = Button(this).apply {
            text = "2. Test Print (Draft 136-Col)"
            setOnClickListener { runTestPrint() }
        }

        val btnPrintSettings = Button(this).apply {
            text = "3. Enable System Print Service"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_PRINT_SETTINGS))
            }
        }

        layout.addView(title)
        layout.addView(statusText)
        layout.addView(btnConnect)
        layout.addView(btnTestPrint)
        layout.addView(btnPrintSettings)
        setContentView(layout)
    }

    private fun connectPrinter() {
        val devices = driver.findPrinterDevices()
        val device = devices.firstOrNull()
        if (device == null) {
            statusText.text = "Koi USB Printer nahi mila. OTG cable aur printer power check karein."
            return
        }

        driver.requestPermission(device) { granted ->
            runOnUiThread {
                if (granted && driver.connect(device)) {
                    statusText.text = "Connected: ${device.productName ?: "TVS MSP 245 Star"}"
                } else {
                    statusText.text = "USB permission deny hui ya connect nahi ho paya."
                }
            }
        }
    }

    private fun runTestPrint() {
        val devices = driver.findPrinterDevices()
        val device = devices.firstOrNull()
        if (device == null) {
            statusText.text = "Printer connected nahi hai."
            return
        }
        if (!driver.isConnected() && !driver.connect(device)) {
            statusText.text = "Pehle 'Connect & Allow USB Permission' par click karein."
            return
        }

        val sampleText = buildString {
            appendLine("================================================")
            appendLine("         TVS MSP 245 STAR - ANDROID TEST        ")
            appendLine("================================================")
            appendLine("Mode     : 9-Pin Epson ESC/P (USB OTG)")
            appendLine("Status   : Print OK!")
            appendLine("------------------------------------------------")
        }

        val ok = driver.printText(sampleText, condensed = false, nlq = false, formFeedAtEnd = true)
        statusText.text = if (ok) "Test print bhej diya gaya!" else "Print fail hua."
    }

    override fun onDestroy() {
        driver.disconnect()
        super.onDestroy()
    }
}

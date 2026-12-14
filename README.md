# TVS MSP 245 Star (9-Pin Dot Matrix) Android Driver (USB OTG + ESC/P)

TVS Electronics MSP 245 Star ke liye official Android driver/APK available nahi hai (official drivers sirf Windows aur Linux ke liye hain). Lekin kyunki yeh printer **Epson ESC/P (9-Pin)** emulation aur **USB 2.0 (USB Printer Class 7)** support karta hai, is driver package se aap Android par USB OTG ke zariye directly print kar sakte hain.

## Package Contents
- `TvsMsp245UsbDriver.kt`: Direct USB Host API (`UsbManager`) + 9-pin ESC/P command engine (Draft/NLQ, 10/12/15 CPI, Condensed 136-column mode, Form Feed, aur 9-pin `ESC * 0` Bitmap graphics).
- `TvsMsp245PrintService.kt`: Android system `PrintService` jo PDF/Chrome/Billing apps ke native Print dialog me printer ko show karta hai.
- `AndroidManifest.xml`, `device_filter.xml`, `print_service.xml`: Required Android config files.

## Android Studio me Kaise Use Karein
1. Android Studio me ek naya Kotlin project banayein (Min SDK 21+, Target SDK 34).
2. `app/build.gradle.kts` me `kotlinx-coroutines-android` aur `androidx.core:core-ktx` dependencies ensure karein.
3. In files ko apne `app/src/main/` folder me copy karein.
4. **Printer Mode Check**: Printer par **Epson ESC/P** emulation selected hona chahiye (factory default ESC/P hota hai).
5. Phone/Tablet ko **USB OTG cable** se TVS MSP 245 Star ke USB port se connect karein.
6. App se ek baar `driver.requestPermission(device)` call karke USB permission allow karein, uske baad:
   - **Billing / Text Printing (Fastest)**: `driver.printText("Invoice...", condensed = true)` use karein.
   - **Any App / PDF Printing**: Android Settings > Connected devices > Printing me **"TVS MSP 245 Star Driver"** enable karein.

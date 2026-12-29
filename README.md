# BlueMap

Standalone Bluetooth HID controller derived from MoonMap (feature/glide-typing, 9afd28dc9b0e55b968ccb8dc4555372b98c00ef2). See LICENSE.txt and docs/GLIDE.md.

Android 9+ ARM64 phone with HID Device profile. Pair in Android settings. Keep BlueMap in the foreground, select the tablet at the top or in Settings → Bluetooth. Empty space is a relative touchpad. Use the keyboard icon, edit handle and template manager as in MoonMap. Import via clipboard. Bluetooth sends key positions, so select the appropriate keyboard layout and IME on the receiving device. Unicode direct input is unavailable.

Build with JDK 25 and Android SDK 37. Run `bash scripts/setup-glide.sh` then `./gradlew assembleDebug`.

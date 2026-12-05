# Thermal Lab

A standalone Android diagnostics app for validating device thermal sensors and CPU usage sources independently of GameShift.

## Test coverage

- Android `thermalservice` through Shizuku: named sensor records, HAL type, value, and status.
- Android `hardware_properties` through Shizuku: CPU, GPU, and skin temperature arrays, plus per-core CPU counters.
- Unprivileged access: readable `/sys/class/thermal`, `/sys/class/hwmon`, and `/proc/stat` sources.
- Source comparison and explicit reporting of unavailable or denied sources.

Thermal values are reported as exposed by Android or the vendor HAL. The app cannot independently establish physical silicon junction temperature.

## Build

Open the project in Android Studio or build with a compatible Android Gradle Plugin 9.3 / Gradle 9.5 environment.

## Runtime

Shizuku is optional. Without it, the app tests only sources accessible to an ordinary application. Refresh is manual; the app does not run a background monitor or polling service.

## Package

`com.revivelabs.thermallab`

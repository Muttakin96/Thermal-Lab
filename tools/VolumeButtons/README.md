# Volume Buttons

A single Android APK installs two launcher shortcuts:

- **Volume +** increases the suggested/default stream volume by one step.
- **Volume −** decreases the suggested/default stream volume by one step.

Both shortcuts share the same minimal activity implementation. Each action finishes immediately; there is no settings UI, service, or background work.

Build with:

```sh
gradle --no-daemon assembleDebug
```

# Compatibility notes (OBLIVION OS)

This is an assessment, not a compatibility promise. OBLIVION OS carries the upstream Winlator compatibility stack on an ARM64 Android device. No game is guaranteed to run on the target device.

## Target device

- Motorola Moto E13 — Android 13 (API 33), Unisoc T606 (Cortex-A75/A55), Mali-G57 MP1 GPU, 8 GB RAM.
- ARM64 only (`arm64-v8a`); 32-bit titles are not supported.
- ADRS/Oadic: Turnip is Adreno-specific and will not help on an Mali GPU. Consider Zink or a configured Vortek/Gladio path; performance and driver behaviour must be measured on the device.

## Memory and storage

- The APK is large (~143 MB of assets, ~11 MB of prebuilt `.so`, plus the root filesystem extracted into the container at runtime).
- Runtime downloads of components (`installable_components`, `wine_addons`) happen from upstream URLs at runtime; they add tens of MB per install and must have free space.
- Plan for multiple GB: the root filesystem, graphics drivers, shaders, user games and per-container storage can consume substantial space. Do not equate advertised RAM with physical memory available to a game.

## Performance

- Wine + Box64 on an 8 GB low-end SoC is lightly tested in theory — do not promise performance. Expect low frame rates and heat for demanding titles; stability over visuals. If a game is not stable, change the Box64 preset or graphics driver in the container settings; the default Box64 preset is not guaranteed good.

## Testing status

- Not yet verified on an actual device. Validate install/launch and a benchmark with a modest title on the target device before recommending any specific game.
- Initial build is verified via CI; the CI runs `:app:assembleDebug` and `:app:testDebugUnitTest`.

## Atmospheric notes

- The About dialog retains the required attribution to Winlator (LGPL-2.1) and third-party components.
- No game files are distributed with this repository; users supply lawfully obtained games.

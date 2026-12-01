# LayerKeys

Native Android SoundFont player: layered patches, a read-only performance page for instant patch switching,
USB MIDI keyboard input (M-Audio Keystation 49), audio output device selection, and low-latency engine options.

Engine: TinySoundFont (SF2 synth, bundled as `tsf.h`) + Oboe (AAudio/OpenSL ES). UI: Jetpack Compose.

## Build with GitHub Actions
1. Create a GitHub repo and push the contents of this folder (the `.github` folder must be at the repo root).
2. Open the repo's **Actions** tab, the workflow **Build Android APK** runs on every push to main/master
   (or tap **Run workflow**).
3. When it finishes, open the run and download the artifact **LayerKeys-release-apk** (optimised) or
   **LayerKeys-debug-apk**. Unzip, install the .apk.

No Gradle wrapper is needed; the workflow installs Gradle 8.7, the NDK and CMake itself.

## Using it
1. **Patches tab > Import .sf2**: pick your SoundFont files (SF2 only, not SF3/SFZ).
2. **New patch > + Add layer**: choose a SoundFont and a preset. Add up to 3-4 layers. Per layer: volume, pan,
   transpose, key range and velocity range (for splits). Use the test keys to audition, then **Save patch**.
3. **Settings > MIDI input**: plug the Keystation 49 in via USB OTG and select it. It reconnects automatically.
   Program Change messages switch patches (program 0 = first patch).
4. **Settings > Audio output**: pick speaker, wired headset or a USB audio interface.
5. **Perform tab**: big buttons, no editing, tap to switch patches.

## Latency options (Settings)
- Audio API: Auto / AAudio / OpenSL ES
- Performance mode: Low latency / Standard / Power save
- Exclusive or shared stream
- Sample rate: device native (best) / 44.1 / 48 kHz
- Buffer size in bursts (1 = lowest latency) + Adaptive buffer that grows itself when it detects crackle
- Max voices per layer (16 to 128), master volume
- Live readout of API, buffer size in ms and underrun count

## Notes
- SoundFonts load fully into RAM (about 2x the file size). Use "Free SoundFont memory" if needed.
  "Preload" is off by default so a huge library cannot crash the app on start.
- If the audio output you picked is unplugged, the engine falls back to the system default.
- Bluetooth speakers add 100+ ms latency; wired or USB audio is recommended for playing live.

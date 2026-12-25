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

## What's new in v3
- **Built-in synth layer**: Patches > edit a patch > **+ Synth layer**. It sits next to SoundFont layers, so you can stack a synth pad under a piano.
  - 2 oscillators (sine / triangle / saw / square) with octave, detune and pulse width, plus a sub oscillator and noise
  - Resonant filter (low-pass / high-pass / band-pass) with its own ADSR, key tracking and velocity
  - Amp ADSR, LFO (pitch, filter, tremolo), pitch bend, sustain pedal, and mod wheel for vibrato
  - 8 factory presets to start from (Warm Pad, Saw Lead, Sub Bass, Pluck, Soft Organ, Strings, Square Keys, Init Saw)
- **Effects**: chorus, ping-pong delay and reverb. Each layer (SoundFont or synth) has send levels; the effect settings live on the patch ("Patch effects" card).
  Reverb and delay tails keep ringing when you switch patches.
- Synth voices per layer follow the "Max voices per layer" setting (16 gives 4 voices, 32 gives 8, 64 or more gives 16).

## What's new in v2
- **Smooth patch switching**: the previous patch's held notes ring out through their release instead of cutting off.
- **Setlists**: separate Perform layouts for different events. Library > Scenarios > Edit layout.
  Tap a tile to pick it up, tap another tile to move it there. Set colour, wide tiles and column count per setlist.
  Setlists switch from the buttons at the top of the Perform page. MIDI Program Change picks the Nth tile of the active setlist.
- **Player tab**: load stems/loops (WAV, MP3, M4A, OGG, FLAC), play/pause/seek, per-track volume, mute and loop.
  All tracks share one clock so they stay in sync, and they are mixed in the same low-latency engine as the keys.
  The Perform page also has a mini Play/Stop for the stems.
- **Background play**: a foreground service keeps the keyboard, MIDI and stems alive when you switch apps or close the window.
  Use the notification's Quit button (or Settings > Quit) to stop everything.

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
- Background play needs the notification permission on Android 13+ (the app asks once).
  For best results set the app to Unrestricted in battery settings (Settings tab has a shortcut).
- Stems are decoded into RAM (about 10 MB per minute per track).
- Bluetooth speakers add 100+ ms latency; wired or USB audio is recommended for playing live.

## What's new in v10
- **Attack per sound**: Envelope tab on every layer (SoundFont, synth, sampler): Attack is the sound's own, Instant, or Custom (10 ms to 8 s) for soft pads and swells, together with Release and the sustain pedal switch. Heard live while you drag.
- **Tabs instead of long scrolls**: Settings (Look / Audio / MIDI / System), Stems > Setup (Tracks / Tempo / Sections / Metronome / Recordings) and the performance editor (Stems / Cues / Sections and tempo).

## What's new in v9
- **Hear changes as you make them**: in the patch editor every fader, pan, filter, range, release, effect send, synth knob and patch-effect knob now changes the sound live, even on notes you are holding. Nothing waits for you to let go, and the patch is no longer rebuilt after each edit (only when you add, remove, mute or change the sound of a layer).
- **Filter per sound**: every layer (SoundFont, synth or sampler) has its own Filter tab: Off / Low-pass / High-pass, with Cutoff (20 Hz to 20 kHz) and Resonance. The cutoff glides smoothly so turning it never clicks.

## What's new in v8 (UI redesign, part 2)
- **Fix**: a muted layer in the patch editor can be unmuted again.
- **Section pads are safe to scroll**: they sit in a vertical grid (not a sideways strip) and only fire on a clean tap, never when you touch, drag or scroll over them. The pad area scrolls vertically on its own.
- **Automatic patch changes are display-only** on the Play screen in Performance mode: touching or scrolling the cue list does nothing. Use Prev / Next to step through cues.
- **Play screen**: clean Now playing display, patch tiles, and a bottom dock with Transpose, Tempo, Metronome and Levels. Tap a chip to open its panel, tap again to close.
- **Stems tab** (was Player): **Live** view with a coloured song timeline and playhead, transport, TAP pad, section pads, tempo, and mute pads for each stem. **Setup** view has importing, tempo, sections, metronome and recordings.

## What's new in v7 (UI redesign, part 1)
- **Patch editor as a mixer**: each layer is a strip with a vertical fader (tap or drag), a colour tag (SF / SYNTH / SAMPLER) and an On/Muted switch. Tap a strip to edit it in tabs: Mix, Sound, Range, Release, Effects. The FX strip edits the patch-wide chorus, delay and reverb. + Layer adds a SoundFont, synth or sampler layer.
- **Library tab** (replaces "Patches"): Patches, Scenarios, Performances and Sounds in one place, with search, backup/export and confirmations before deleting.
- **First-run setup**: pick a look, connect your keyboard, choose the audio output, import a SoundFont or create a starter synth patch. Skippable. Existing users with patches skip it automatically.

## What's new in v4
- **Three themes** (Settings > Appearance): Stage Red, Midnight Blue, Studio Grey.
- **New Perform page**: big "Now playing" display, tiles with press feedback, swipe left/right to change scenario, Lock button (hold to unlock) that hides the navigation so nothing changes by accident.
- **Scenarios** (renamed from setlists): patch layouts for moments like worship or praise. No automation, no stems of their own.
- **Performance mode** (switch at the top of Perform): each performance has its own stems and patch cues that follow the stems' clock. Create them in Library > Performances.
- **Synth knobs**, collapsible sections everywhere, collapsible layer cards.

## What's new in v5
- **Sampler layer** (third layer type next to SoundFont and Synth): plays multisampled instruments.
  Patches > **Import sampler instrument**, then in a patch tap **+ Sampler layer**.
  - **.sfz instruments**: select the .sfz and ALL of its sample files together (WAV, FLAC, OGG, MP3). Supported: key/velocity ranges, root key, tuning, volume, pan, loop modes, offset/end, amp envelope (attack, decay, sustain, release).
  - **Plain WAV sets**: name files by note (C3.wav, F#2.wav or 60.wav) and they are mapped across the keyboard automatically.
  - Not supported: SFZ filters/effects, round-robin, key switches, release triggers. Subfolders are flattened, so sample files are matched by file name.
  - Instruments are decoded into RAM (about 10 MB per minute of stereo audio), so very large libraries may not fit on a phone.
- **Global transpose** (Perform page, -12 to +12 semitones): shifts everything the keys play, on every patch, and is remembered. Tap the number to reset to 0. Key splits stay on the physical keys; stems are not transposed.
- **Release and sustain per layer** (layer card > "Effects, release and sustain"): release can be the sound's own, **Kill** (cut instantly when you lift the key) or **Custom** (50 ms to 12 s, for longer pads or tighter staccato). A per-layer **Sustain pedal** switch decides whether the pedal holds that layer, so the pedal can sustain a piano but not the strings under it. Works on SoundFont, synth and sampler layers.

## What's new in v6
- **Tempo control without pitch change**: Player tab > Tempo card (50% to 150%), plus a Tempo stepper on the Perform page. All stems stay locked together, and performance cues stay on the same musical moments. Enter the stems' original BPM to see the live BPM.
- **Metronome**: Perform page strip for quick start/stop and BPM, full controls in the Player tab (tap tempo, beats per bar, subdivisions, 3 sounds, volume, count-in before the stems start, option to follow the stems' tempo).
- **Recording**: "Rec" button on the Perform page. Records everything the app plays (keys, stems, effects, optionally the metronome) as a 16-bit stereo WAV. Player tab > Recordings: Share, Save as, Use as stem, Delete.
- **Live sections (Ableton-style)**: split the stems into Intro / Verse / Chorus / Bridge... (Player tab > Sections, or the performance editor). On the Perform page every section is a button.
  - **Tap a section**: it enters on the next beat / bar / 2 or 4 bars / end of the current section (Launch setting), sample-accurately, so it always lands in time. A blinking outline shows it is queued.
  - **TAP pad**: tap while a section is queued and it enters right on your tap instead; tap in time while playing and the stems follow your tempo; tap one bar of beats while stopped and the stems start on the next beat at your tempo (count-in).
  - Each section can **Loop**, play **Next**, **Stop**, or play **x2 / x4** then move on. Needs the original BPM (Tempo card) and the first downbeat for beat-accurate launching.
- Times (section starts, performance cues, first downbeat) can now be **typed**: `48`, `48.5`, `0:48` or `1:05.25`, then press Done. The +/- beat and bar buttons still work for nudging.

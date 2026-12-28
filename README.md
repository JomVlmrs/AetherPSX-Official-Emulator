# AetherPSX

**AetherPSX** is an advanced, high-fidelity PlayStation Portable (PSP) and PlayStation 1 (PS1-to-PSP) emulator built natively for Android in Kotlin and Jetpack Compose. It faithfully replicates the iconic **XrossMediaBar (XMB)** interface, Memory Stick file hierarchy (`ms0:/`), MIPS R4000/R3000A HLE execution engine, and authentic handheld controls.

---

## Key Features

1. **Authentic PSP XMB Interface & GUI**
   - **Horizontal Category Crossbar:** Settings, Photo, Music, Video, Game, and Network categories with glowing circular icons, smooth scale transitions, and dynamic silk wave backgrounds.
   - **Live Status Bar:** Real-time clock, battery percentage, memory stick usage indicator, and music player status.
   - **Official Gameboot Splash:** Authentic black screen Sony Computer Entertainment startup sequence and audio chime when launching software.

2. **Manual Memory Stick Folder Structure (`ms0:/`)**
   - Mirrors the exact folder hierarchy of a real-life handheld PSP:
     - `ms0:/PSP/GAME/` (Homebrew & PS1-to-PSP EBOOTs)
     - `ms0:/PSP/SAVEDATA/` (Save states & snapshots)
     - `ms0:/PSP/PHOTO/` (Wallpapers & screenshots)
     - `ms0:/PSP/MUSIC/` (Audio tracks)
     - `ms0:/PSP/VIDEO/` (Video clips)
     - `ms0:/ISO/` (PSP `.iso` and `.cso` disc images)
     - `ms0:/PSP/SYSTEM/` / `ms0:/PSP/THEME/` / `ms0:/seplugins/`
   - **Directory Selection & Mirroring:** Pick any directory on your device storage to mirror the complete PSP folder structure instantly.

3. **Multi-Format ROM & Disc Compatibility**
   - Parses and inspects `.iso`, `.cso`, `.pbp` (PSP & PS1-to-PSP EBOOTs), `.bin`, `.img`, `.exe`, and `.elf` files.
   - Extracts real `PARAM.SFO`, `ICON0.PNG`, and `PIC1.PNG` metadata directly from disc images.

4. **Wireless Controller Detection & Handheld Controls**
   - **Auto-Hide Virtual Controls:** Automatically detects paired Bluetooth wireless gamepads (Xbox, PlayStation DualShock/DualSense, generic controllers) and seamlessly hides the virtual touch overlay.
   - **Authentic Handheld Layout:** On-screen D-pad, analog nub, L/R shoulder triggers, face buttons (△, ○, ✕, □), and SELECT/START buttons styled after the classic PSP handheld.

5. **MIPS HLE Emulator Core**
   - Pure-Kotlin MIPS R4000/R3000A instruction decoder, virtual memory manager, and HLE kernel syscall router.

---

## Getting Started

1. **Place ROMs Manually:** Drop your PSP `.iso` / `.cso` / `.pbp` or PS1 files into the `ISO/` or `PSP/GAME/` folder on your device storage (accessible via the in-app Memory Stick folder browser).
2. **Launch via XMB:** Navigate to the **Game** category on the XMB, select your game, press **Enter (✕)** to experience the authentic gameboot splash and start gameplay.
3. **Connect a Gamepad:** Pair any Bluetooth controller to automatically hide touch controls and enjoy full physical gamepad navigation.

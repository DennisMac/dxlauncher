# Meta Quest 3 (Standalone VR)

## Status

Standalone OpenXR + Vulkan VR port for Meta Quest 3 (arm64-v8a, Android API 30+,
`io.github.juggymcnutty.dx.quest`, labeled **Deus Ex VR**). Runs natively on the
headset at 90% recommended eye resolution (~1856x1984 per eye) with 2x MSAA,
stereoscopic 3D rendering, exact 6DoF quaternion head tracking, sRGB color/gamma,
exact asymmetric OpenXR frustum culling, crisp 2x-scaled 4:3 OpenXR
quad HUD/menus/conversations with 6DoF laser-pointer selection, head-directed
movement, 30-degree snap turning (toggleable to smooth turn), 6DoF tracked 3D
weapon viewmodels, converging 3D gold/cyan laser sight with pickup magnetism,
an in-VR **Control Palette (`B`)** & **Virtual Keyboard (`Y` in UI)**, and Quest Touch haptics.

## Build and run

From WSL2 Ubuntu (or Linux) in `port-ex-machina/`:

```sh
scripts/dx.sh deps  quest   # Android SDK/NDK/JDK, SDL3, and Khronos OpenXR loader 1.1.65
scripts/dx.sh build quest   # launcher libs + DXEngine-quest (libmain.so with DXE_OPENXR=1)
scripts/dx.sh stage quest   # produces build/quest/app/DeusEx.apk
```

Sideload to a Quest 3 connected via `adb`:

```sh
adb install -r build/quest/app/DeusEx.apk
adb shell appops set io.github.juggymcnutty.dx.quest MANAGE_EXTERNAL_STORAGE allow
```

Copy your Deus Ex (1112fm) folders (`Help`, `Maps`, `Music`, `Sounds`, `System`,
`Textures`) to `/sdcard/Games/DeusEx/` on the Quest 3 — or simply launch **Deus Ex VR**
from **App Library → Unknown Sources** and use the built-in **Wi-Fi Game Loader**
(`http://<Quest-IP>:8080`) to upload your Steam/GOG `Deus Ex` folder straight from
your PC or phone browser.

## Controls (Quest Touch)

### Menus / Inventory / Conversations (world-locked panel)
- **Right Controller Pointer:** Point at menu panel to aim cursor (thumbstick fallback)
- **A / Right Trigger:** Left Click
- **X / Left Trigger:** Right Click
- **B / Left Menu:** Escape / Back
- **Y:** Toggle Virtual QWERTY Keyboard (for computer terminals, logins, and save names)
- **Left / Right Grips:** Scroll Up / Down
- **Right Stick Click (R3):** Re-center menu panel in front of you

### Gameplay
- **Left Thumbstick:** Head-directed movement (analog walk on partial tilt, run on full tilt; climbs ladders smoothly using head pitch + stick direction)
- **Right Thumbstick Left / Right:** Selectable Snap Turn (`15° / 30° / 45°`, click **R3** to toggle Smooth Turn)
- **Right Thumbstick Up / Down:** Previous / Next belt item
- **Active Controller Aim:** 6DoF weapon aim & interact + 3D cyan/gold laser sight (Right or Left hand); raise a scoped weapon to chin or Binoculars to eyes for native **4× VR optical zoom** with circular lens vignette (Sniper aperture tracks 6DoF aim)
- **Dominant Trigger / Grip:** Fire / Use, Interact, Pick Up, Drop Carried Box, or re-equip last held item when hand is empty
- **Off-Hand Trigger / Grip:** Reload (`;`) / Light (`F12`), or **Two-Handed Rifle Stabilization** when gripping near a rifle/shotgun/heavy weapon foregrip
- **A / X / Y / L3:** Jump / Inventory (`I`) / Goals & Notes (`G`) / Crouch Toggle (`X`) + optional **Physical Crouch** (`DUCK: ON/OFF`)
- **B:** Open/close **VR Control Palette** (pauses game; live Augmentation names & active status `F3`–`F12`, Belt Slots `1`–`0`, Switch Ammo, Toggle Scope/Laser, Drop Item, Holster, Walk/Run, Lean Left/Right, Quick Save/Load, Snap/Smooth Turn & Angles, HUD Opacity & **Auto-Hide HUD**, **Seated Height Offset**, **Left-Handed Mode**, **Physical Crouch**, live per-weapon **`ALIGN GUN`** calibrator, and Virtual Keyboard — all VR settings persist in `System/vr-settings.ini`)
- **Left Menu (`≡`):** Main Menu (`Escape`)

## What differs from the branch it started from (`android`)

- `ports/quest/port.sh`: Fetches Khronos `openxr_loader_for_android` 1.1.65 AAR,
  bundles `libopenxr_loader.so`, sets package ID `io.github.juggymcnutty.dx.quest`,
  and launches `DXActivity` directly in VR (`APK_LAUNCHER=0`).
- `ports/quest/engine.cmake`: Enables `DXE_OPENXR=ON` and points `DXE_OPENXR_PREFIX`
  to `deps/prefix/quest-openxr`.
- `ports/quest/apk/AndroidManifest.xml` & `ports/quest/tools/apk.sh`: Adds Meta
  Quest VR manifest features/metadata (`android.hardware.vr.headtracking`,
  `com.oculus.supportedDevices`, `com.oculus.vr.focusaware`,
  `com.oculus.intent.category.VR`) and Khronos OpenXR runtime broker queries.
- `ports/quest/apk/java/.../DXActivity.java`: Defaults to `/sdcard/Games/DeusEx`
  when started directly from Quest Unknown Sources.
- `DXEngine-quest`: Adds `DXEngine/VR/OpenXRSystem.{h,cpp}`, `XR_KHR_vulkan_enable2`
  hooks in `DXGPU`, sRGB OpenXR swapchain presentation in `VulkanRenderDevice`,
  and exact quaternion 6DoF stereo rendering + OpenXR frustum culling in
  `RenderSubsystem`, `RenderScene`, and `VisibleFrame`.

## Verified

- Verified on **Meta Quest 3** (Android API 34, Adreno 740 Vulkan):
  - Stereoscopic 3D rendering at 90% eye resolution + 2x MSAA, sRGB gamma/color, and wide-FOV culling.
  - Exact 6DoF head tracking (yaw, pitch, roll, translation) in gameplay and cutscenes.
  - Crisp 2x-scaled 1280x960 (4:3) HUD, world-locked menus, and perpendicular 8 m conversation dialogs with 6DoF right-hand laser-pointer selection.
  - Head-directed movement, snap/smooth turning, 6DoF tracked 3D weapon viewmodels (+7 deg yaw aligned), converging 3D gold/cyan laser sight for pickups/aiming, and Quest Touch haptic feedback.

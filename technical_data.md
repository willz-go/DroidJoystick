# Technical Data — Joystick Sender (`droid_sensor`)

Technical description of the project as of the code reorganization.
Application id `com.joystick.sender`, Gradle project name `JoystickSender`, app label "Wheel Joystick".

---

## 1. What the app is

An Android phone/tablet is turned into a **touch control surface** — a configurable dashboard of
virtual joystick controls (thumbsticks, sliders, switches). The intent is that the live values of
those controls, plus the phone's own orientation from its motion sensors, are streamed over
**UDP** to a PC.

The project is in two halves at the moment:

| Half | Where | Status |
|---|---|---|
| Touch control dashboard (Compose) | `app/src/main/java/com/joystick/sender/` | **Active.** Runs, renders, responds to touch. |
| Sensor capture + UDP/OpenTrack transmission | `app/src/main/java/com/joystick/sender/PoC.bkp` | **Parked reference.** Working proof of concept, not compiled — the `.bkp` extension keeps it out of the Kotlin source set. To be merged in later. |

The current dashboard build has **no networking and no sensors**. Control values live only in
memory and are shown on screen.

---

## 2. Build configuration

From `app/build.gradle.kts` and `settings.gradle.kts`:

| Setting | Value |
|---|---|
| Android Gradle Plugin | 8.3.2 |
| Kotlin | 1.9.24 |
| Compose compiler extension | 1.5.14 (must stay matched to the Kotlin version) |
| `compileSdk` / `targetSdk` | 34 |
| `minSdk` | 26 (Android 8.0) |
| Java / JVM target | 17 |
| UI toolkit | Jetpack Compose (`buildFeatures { compose = true }`), Material 3 1.2.0 |

Dependencies: `core-ktx`, `activity-compose`, `compose.ui`, `compose.ui-graphics`, `material3`,
and `kotlinx-coroutines-android` — the last one is pre-added for the future background UDP work
and is **not used yet**.

There is a `gradle/libs.versions.toml` present but the module declares versions inline; the
version catalog is not currently wired up.

### Manifest

`AndroidManifest.xml` declares `INTERNET` and `ACCESS_NETWORK_STATE` (for the future UDP
transmission — currently unused), a single exported launcher `MainActivity`, a no-action-bar
device-default theme, and `android:screenOrientation="landscape"`.

Orientation is locked twice, on purpose and with slightly different meanings: the manifest pins
`landscape`, and `MainActivity` sets `SCREEN_ORIENTATION_USER_LANDSCAPE` at runtime, which lets the
operator flip between the two landscape directions but never into portrait.

---

## 3. Source layout

The whole app previously lived in a single `MainActivity.kt`. It is now split by responsibility.
**Behaviour is unchanged** — this was a pure move-and-comment refactor, verified by a clean
`:app:compileDebugKotlin`.

```
app/src/main/java/com/joystick/sender/
├── MainActivity.kt              Entry point only: lock orientation, build layout, host Compose.
│
├── model/                       Control definitions and live values. No Compose UI here.
│   ├── ControlButton.kt         Abstract base: id, type, grid position + span, configToJson().
│   ├── Orientation.kt           HORIZONTAL / VERTICAL enum (ours, not Compose's).
│   ├── Thumbstick.kt            2x2 self-centering 2-axis stick. Holds x, y in pixels.
│   ├── Slider.kt                Latching 1-axis control. Holds currentValue in min..max.
│   ├── SwitchButton.kt          2-state switch.        (model is a stub)
│   ├── ThreewaySwitch.kt        3-position switch.     (model is a stub)
│   └── PlaceholderButton.kt     An empty grid cell.
│
├── layout/                      What exists on the dashboard and where.
│   ├── GridSpec.kt              ROWS = 4, COLS = 8. Single source of truth.
│   └── UIManager.kt             State holder: builds and owns the list of controls.
│
└── ui/
    ├── DashboardScreen.kt       The grid: turns (row, col, span) into absolute placement.
    ├── ControlRenderer.kt       Tile chrome + the single model -> composable dispatch `when`.
    ├── theme/Theme.kt           AppColors palette + JoystickTheme (forced dark).
    └── controls/                One file per widget.
        ├── ThumbstickControl.kt      implemented
        ├── SliderControl.kt          implemented
        ├── SwitchControl.kt          visual stub
        ├── ThreewaySwitchControl.kt  visual stub
        └── PlaceholderControl.kt     implemented (draws "--")
```

The guiding rule: **`model/` never imports UI**, so the same control objects can later be
serialized, restored from a saved profile, or fed to the network layer untouched. `Thumbstick` and
`Slider` do import `androidx.compose.runtime` for `mutableFloatStateOf` — that is the observable
state primitive, not UI, and it is what makes touch updates redraw the screen with no listeners.

---

## 4. Architecture

### Data flow

```
UIManager.controls  ──read──>  DashboardScreen  ──dispatch──>  RenderControlItem
   (snapshot list)                                                    │
                                                                      ▼
                                                            CustomThumbstick / CustomSlider / …
                                                                      │
                                                            touch gesture writes back
                                                                      │
                                                                      ▼
                                                    Thumbstick.x/.y , Slider.currentValue
                                                    (mutableFloatStateOf → auto-recompose)
```

There is no ViewModel, no repository, no coroutine. `UIManager` is held by the Activity as a plain
field, so it survives recomposition (but **not** a configuration change or process death — see
§7). Control values are read directly off the model objects by the composables.

### The control model

`ControlButton` is the abstract base for everything on the grid:

| Field | Meaning |
|---|---|
| `id` | Stable unique name — this is what the PC receiver will identify the axis by. |
| `type` | Machine-readable tag: `"thumbstick"`, `"slider"`, `"switch"`, `"threeway_switch"`, `"placeholder"`. |
| `row`, `col` | Zero-based coordinate of the control's **top-left** cell. |
| `rowSpan`, `colSpan` | How many cells it covers. Default 1x1. |

`configToJson()` serializes the *layout* (not the live value) into a `JSONObject`. `Slider`
overrides it to add `orientation` and `size`. **It is currently never called** — it is the intended
handshake payload that would tell the receiver which controls exist before the value stream starts.

`Slider` does something worth calling out: it takes a `size` in grid cells and maps it onto the
correct axis in its constructor —

```kotlin
rowSpan = if (orientation == Orientation.VERTICAL) size else 1,
colSpan = if (orientation == Orientation.VERTICAL) 1 else size
```

— so the grid renderer never has to know anything about slider orientation.

### The grid

`DashboardScreen` uses **absolute positioning**, not a `LazyVerticalGrid` or nested rows/columns:

```kotlin
val cellWidth  = maxWidth  / GridSpec.COLS   // 1/8 of the screen
val cellHeight = maxHeight / GridSpec.ROWS   // 1/4 of the screen

Modifier.offset(x = cellWidth * control.col, y = cellHeight * control.row)
        .width(cellWidth  * control.colSpan)
        .height(cellHeight * control.rowSpan)
        .padding(4.dp)                        // gutter between tiles
```

That is deliberate: controls span multiple cells (2x2 thumbstick, 3-cell sliders) and absolute
placement handles overlap with no measurement gymnastics. Cell size is derived from the real screen
size, so the layout adapts to any device without breakpoints.

`UIManager.initializeEmptyGrid()` builds the layout in two phases:

1. Place the hand-authored controls at their fixed coordinates.
2. Sweep all 4x8 cells and drop a `PlaceholderButton` into every cell not already covered.
   The occupancy test accounts for spans, so it is a range check on both axes rather than an
   equality on `row`/`col`:
   ```kotlin
   r >= ctrl.row && r < ctrl.row + ctrl.rowSpan &&
   c >= ctrl.col && c < ctrl.col + ctrl.colSpan
   ```

### The default layout

| id | Type | row, col | Span | Notes |
|---|---|---|---|---|
| `thumb_1` | Thumbstick | 0, 0 | 2x2 | rows 0-1, cols 0-1 |
| `throttle_v` | Slider, VERTICAL | 0, 4 | 3x1 | rows 0-2, col 4, range -100..100 |
| `pitch_h` | Slider, HORIZONTAL | 3, 4 | 1x3 | row 3, cols 4-6, range -100..100 |
| `fire_btn` | SwitchButton | 1, 2 | 1x1 | stub |
| `flap_switch` | ThreewaySwitch | 2, 2 | 1x1 | stub |

12 of the 32 cells are occupied; the remaining 20 are auto-filled with placeholders named
`ph_<row>_<col>`. Columns 3 and 7 are entirely free.

---

## 5. Implemented controls

### Thumbstick — `ui/controls/ThumbstickControl.kt`

Two-axis, **self-centering**. Three design points:

- **Square travel, not circular.** X and Y are clamped independently to the same `±maxExtent`, so
  the thumb reaches the corners. The base is therefore drawn as a rounded *square* — the graphic
  matches the physical constraint. A circular stick would need `hypot`-based clamping instead.
- **Accumulated deltas.** `detectDragGestures` gives a per-frame `dragAmount` which is *added* to
  the current offset, so the stick moves relative to itself rather than teleporting to the finger.
- **Spring return.** `onDragEnd` *and* `onDragCancel` both reset to `(0f, 0f)`.

Geometry:

```
maxExtent = min(tileWidth, tileHeight) / 2 − 24.dp     (24.dp = thumb radius)
base half-extent = min(tileWidth, tileHeight) / 2 − 10.dp
```

`stick.x` / `stick.y` are stored **in pixels, in Compose screen coordinates** (+y is *down*). The
on-screen readout normalizes to `-100..100` and flips the Y sign, so "stick pushed up" reads
positive to the operator. That sign convention is a detail the network layer will have to respect.

Cosmetic note: at full deflection the thumb's outer edge reaches the tile edge, which is 10.dp
past the drawn base edge — so the thumb slightly overhangs the base in the corners. Harmless, but
it is why the two constants (10 and 24) differ.

### Slider — `ui/controls/SliderControl.kt`

Hand-drawn rather than Material's `Slider`, because Material has no vertical orientation.
**Latching** — it keeps its position when released, which is the key difference from the thumbstick.

It is **stateless / hoisted**: it renders the `value` it is given and reports changes through
`onValueChange`; `Slider.currentValue` in the model is the sole owner of the state.

Touch → value:

1. The gesture gives an absolute position inside the control (`change.position`).
2. Divide by the control's length → a `0..1` fraction, `coerceIn(0f, 1f)` so dragging past the end
   saturates instead of overshooting.
3. **VERTICAL inverts** it (`1f - …`), because screen Y grows downward while the operator expects
   the top of the rail to be the maximum.
4. Map onto `min..max`.

Note this is **absolute** positioning (knob jumps to the touch point), unlike the thumbstick's
relative accumulation. `orientation` is used as the `pointerInput` key, so changing it rebuilds the
gesture handler.

Rendering: an 8.dp rail across the middle plus a 24.dp knob offset along `(length − knobSize) *
fraction` (with `1f - fraction` for vertical, since the knob is anchored at the top). Knob colour
comes from `MaterialTheme.colorScheme.primary`; everything else comes from `AppColors`.

---

## 6. Not implemented yet

| Item | Current state | What's needed |
|---|---|---|
| **SwitchButton** | Model has no state field; UI draws a static `"SWITCH"` label. | Add `var isOn by mutableStateOf(false)`; implement tap-to-toggle + visual on/off state in `SwitchControl.kt`. |
| **ThreewaySwitch** | Model has no state field; UI draws a static `"3-WAY"` label. | Add a position field (`-1 / 0 / +1` or a small enum); implement a three-detent selector in `ThreewaySwitchControl.kt`. |
| **UDP transmission** | Nothing. Permissions and the coroutines dependency are in place. | Port from `PoC.bkp` (see §7). |
| **Sensor / orientation input** | Nothing in the Compose app. | Port from `PoC.bkp`. |
| **Layout persistence / editing** | Layout is hard-coded in `initializeEmptyGrid()`. | `UIManager` is the seam; `configToJson()` is the start of a serialization format. |
| **Server IP/port configuration UI** | Nothing in the Compose app. | `PoC.bkp` has a working `AlertDialog` version to port. |
| **State survival** | `UIManager` is a plain Activity field. | Values are lost on configuration change or process death. A `ViewModel` or `rememberSaveable` would fix it if that matters. |

Both stub composables already receive their model object as a parameter, so implementing them
requires no changes to `ControlRenderer.kt` or anything else.

---

## 7. The parked proof of concept — `PoC.bkp`

A complete, previously-working **Activity + classic Android Views** implementation (no Compose).
It is the reference for the networking and sensor work still to come. Key contents:

**Sensors.** Uses `TYPE_GAME_ROTATION_VECTOR` (drift-corrected, no magnetometer — chosen for smooth
motion). `getRotationMatrixFromVector` → `getOrientation` → yaw/pitch/roll in degrees. Registered at
`SENSOR_DELAY_GAME` in `onResume`, unregistered in `onPause` to save power.

**Recentering.** "Reset Rotation" captures the current raw angles as offsets so the present
orientation becomes `(0, 0, 0)`.

**Noise filter.** A user-adjustable threshold (`SeekBar`, 0–1°) — an angle is only committed if it
moved further than the threshold from the last registered value, which kills jitter when the phone
is still. Angle math uses a `normalizeAngle` helper that wraps into `-180..180` and an
`angleDifference` that gives the shortest arc.

**Translation via thumbstick.** A `Handler` loop at 16 ms (~60 fps) integrates
`posZ += multiplier * 50 cm/s * dt`, using real delta time so the speed is frame-rate independent.
Only the Z axis is driven; X and Y are always 0.

**OpenTrack UDP protocol.** This is the important part to preserve:

> Exactly **48 bytes**: six **little-endian** IEEE-754 doubles, in the order
> **`[X, Y, Z, Yaw, Pitch, Roll]`** — translations in centimetres, rotations in degrees.

Built with `ByteBuffer.allocate(48).order(ByteOrder.LITTLE_ENDIAN)`. Little-endian is mandatory
because OpenTrack runs on x86/x64. Sent every frame (60 Hz) via `DatagramSocket`/`DatagramPacket` on
a **single-threaded `Executors` pool** — Android throws if you touch the network on the main thread.
Send failures are swallowed on purpose: UDP is fire-and-forget and a dropped packet must not stall
the loop. `onDestroy` closes the socket and shuts the executor down.

**Server config.** An `AlertDialog` with IP and numeric port fields; on save it resolves
`InetAddress.getByName()` and creates the socket on the background executor.

**Custom thumbstick View.** A `View` subclass with `onTouchEvent`, **circular** clamping via `hypot`
(note: the Compose implementation uses square clamping instead), normalized `-1.0..1.0` output via
an `onStickMoved` callback, and `requestDisallowInterceptTouchEvent` to stop the parent `ScrollView`
stealing the drag.

Porting note: the PoC streams unconditionally at 60 Hz. Merging it with the dashboard means
deciding what the packet actually carries once there are many controls — the fixed 48-byte OpenTrack
frame has room for exactly 6 values, so either the dashboard controls map onto those six axes, or a
second, different packet format is needed alongside it.

---

## 8. Verification

`./gradlew :app:compileDebugKotlin --offline` completes with no errors or warnings after the
reorganization. All 18 source files compile into the expected package structure, with no leftover
classes from the previous monolithic `MainActivity`.

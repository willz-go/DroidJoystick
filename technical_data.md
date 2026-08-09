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

```
app/src/main/java/com/joystick/sender/
├── MainActivity.kt              Entry point only: lock orientation, build layout, host Compose.
│
├── model/                       Control definitions and live values. No Compose UI here.
│   ├── ControlButton.kt         Abstract base: id, type, grid position + span, configToJson().
│   ├── Orientation.kt           HORIZONTAL / VERTICAL enum (ours, not Compose's).
│   ├── SwitchPosition.kt        SOUTH(-1) / NEUTRAL(0) / NORTH(1) lever detents.
│   ├── Thumbstick.kt            2x2 self-centering 2-axis stick. Holds x, y in pixels.
│   ├── Slider.kt                Latching 1-axis control. Holds currentValue in min..max.
│   ├── SwitchButton.kt          2-position latching lever. Holds isOn.
│   ├── ThreewaySwitch.kt        3-position latching lever. Holds a SwitchPosition.
│   ├── RegularButton.kt         Momentary push button. Holds isPressed.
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
    └── controls/                One file per widget. All implemented.
        ├── ThumbstickControl.kt
        ├── SliderControl.kt
        ├── SwitchControl.kt
        ├── ThreewaySwitchControl.kt
        ├── RegularButtonControl.kt
        └── PlaceholderControl.kt     draws "--"
```

The guiding rule: **`model/` never imports UI**, so the same control objects can later be
serialized, restored from a saved profile, or fed to the network layer untouched. The control
models do import `androidx.compose.runtime` for `mutableFloatStateOf` / `mutableStateOf` — that is
the observable state primitive, not UI, and it is what makes touch updates redraw the screen with
no listeners.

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

| id | Type | row, col | Span | Emits |
|---|---|---|---|---|
| `thumb_1` | Thumbstick | 0, 0 | 2x2 | two axes, normalized -100..100 |
| `throttle_v` | Slider, VERTICAL | 0, 4 | 3x1 | -100..100 (rows 0-2, col 4) |
| `pitch_h` | Slider, HORIZONTAL | 3, 4 | 1x3 | -100..100 (row 3, cols 4-6) |
| `fire_btn` | RegularButton | 0, 2 | 1x1 | 1 while held, else 0 |
| `gear_switch` | SwitchButton | 1, 2 | 1x1 | 1 on / 0 off |
| `flap_switch` | ThreewaySwitch | 2, 2 | 1x1 | +1 / 0 / -1 |

Column 2 deliberately stacks the three discrete controls (button, two-way lever, three-way lever)
so they read as one bank.

13 of the 32 cells are occupied; the remaining 19 are auto-filled with placeholders named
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

### Two-way switch — `ui/controls/SwitchControl.kt`

A **latching lever**: flip NORTH (up) for on, SOUTH (down) for off. Default is south / off.
Emits `1` on, `0` off, read off `SwitchButton.value`.

Two ways to operate it, because a lever should feel like a lever but a tile should still be tappable:

- **Flick** — a vertical drag throws the lever that way. Only the *sign* of `dragAmount` matters, so
  a short flick suffices; unlike a slider you never drag the handle the full distance.
- **Tap** — anywhere on the tile toggles it.

Rendering: a vertical rail with detent ticks at both ends and a squat rounded handle (30x20.dp) —
deliberately a different shape from the slider's round knob, so the two don't get confused at a
glance. The handle lights up (`AppColors.Active`) when on and dims (`AppColors.Inactive`) when off.
Handle travel is animated via `animateFloatAsState`; **the model updates instantly** and only the
visual catches up, so an animation in flight never delays what the network layer would read.

### Three-way switch — `ui/controls/ThreewaySwitchControl.kt`

A **latching lever** with three detents: NORTH emits `+1`, NEUTRAL `0`, SOUTH `-1`. Default neutral.
The position is stored as a `SwitchPosition` enum whose `value` field *is* the emitted number, so
no code ever translates between "where the lever sits" and "what goes on the wire".

The interaction is **absolute**, not incremental: whichever vertical third of the tile you touch is
the detent the lever moves to. Tap and drag share the same `positionAt(y, height)` helper, so
dragging slides the lever through the detents under your finger and a tap jumps straight to one.

> Incremental stepping (each flick moves one detent) was the alternative, and was rejected: a
> per-frame drag delta would race through all three positions within a single gesture. Absolute
> mapping also matches how `CustomSlider` reads touch position, keeping the two consistent.

Rendering: same rail-and-handle vocabulary as the two-way switch, with three detent ticks and a
shorter handle (30x16.dp) to leave room for them. Neutral is dimmed; either committed direction
lights up. The readout is signed (`+1` / `0` / `-1`) so north and south are distinguishable.

### Push button — `ui/controls/RegularButtonControl.kt`

**Momentary**, the only non-latching discrete control: reads `1` while held, `0` the instant the
finger lifts. It is to the switches what the thumbstick is to the slider.

The press lifecycle is `detectTapGestures(onPress = ...)`:

```kotlin
control.isPressed = true
tryAwaitRelease()          // suspends until release OR cancellation
control.isPressed = false
```

`tryAwaitRelease()` returns on a normal lift **and** on a cancelled gesture (the system steals the
pointer, the finger slides off the tile, the app is backgrounded mid-press). Both outcomes fall
through to the same line, so there is no code path where the button stays stuck reporting `1` after
the finger is gone — which matters more here than for any other control, since a jammed fire button
is a real failure mode rather than a cosmetic glitch.

Rendering: an arcade-style round face sized to the shorter side of the tile, so it stays circular in
any cell shape. Lights up while held.

### Shared conventions across the discrete controls

- Each model exposes a read-only `value: Int` that is exactly what will go on the wire. The UI reads
  it for the on-screen readout, so display and transmission can never drift apart.
- The whole tile is the touch target, not just the drawn lever — the drawn widget is narrower than
  the tile on purpose, but gestures are attached to the full `fillMaxSize()` area.
- Tap and drag detectors are stacked as two separate `pointerInput` modifiers. They do not fight:
  `detectTapGestures` bails out as soon as the pointer passes touch slop, which is the exact moment
  the drag detector takes over and starts consuming events.
- The readout sits in the bottom-left corner at 8.sp, matching the thumbstick and slider.

---

## 6. Not implemented yet

| Item | Current state | What's needed |
|---|---|---|
| **UDP transmission** | Nothing. Permissions and the coroutines dependency are in place. | Port from `PoC.bkp` (see §7). |
| **Sensor / orientation input** | Nothing in the Compose app. | Port from `PoC.bkp`. |
| **Control labels** | No control carries a display name; tiles show only a numeric readout. | Add a `label` field to `ControlButton` and render it. Matters most for the button and switches, whose function is not visually self-evident. |
| **Layout persistence / editing** | Layout is hard-coded in `initializeEmptyGrid()`. | `UIManager` is the seam; `configToJson()` is the start of a serialization format. |
| **Server IP/port configuration UI** | Nothing in the Compose app. | `PoC.bkp` has a working `AlertDialog` version to port. |
| **State survival** | `UIManager` is a plain Activity field. | Values are lost on configuration change or process death. A `ViewModel` or `rememberSaveable` would fix it if that matters. |
| **Uniform value access** | Each discrete control exposes its own `value: Int`, but there is no common interface across *all* control types. | Once the packet format is decided, either add an abstract accessor to `ControlButton` or have the network layer dispatch on type. |

Every control type now has a working implementation. Adding a *new* one means three steps: a model
in `model/`, a composable in `ui/controls/`, and one branch in the `when` in `ControlRenderer.kt` —
`RegularButton` was added exactly that way and touched nothing else except the default layout.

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

`./gradlew :app:assembleDebug --offline` completes with no errors or warnings, producing
`app/build/outputs/apk/debug/app-debug.apk`. All 21 source files compile into the expected package
structure, with no leftover classes from the previous monolithic `MainActivity`.

This is a compile-level check only. The touch behaviour of the three new controls — the flick
direction on the two-way lever, the third-of-tile mapping on the three-way, and the press/release
edges on the button — has **not been exercised on a device or emulator**.

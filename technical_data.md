# Technical Data — Joystick Sender (`droid_sensor`)

Technical description of the project as of the code reorganization.
Application id `com.joystick.sender`, Gradle project name `JoystickSender`, app label "Wheel Joystick".

---

## 1. What the app is

An Android phone/tablet is turned into a **touch control surface** — a configurable dashboard of
virtual joystick controls (thumbsticks, sliders, switches). The intent is that the live values of
those controls, plus the phone's own orientation from its motion sensors, are streamed over
**UDP** to a PC.

### Two channels, two ports

The app talks to the same host on three ports:

| Channel | Transport | Port | Payload |
|---|---|---|---|
| Rotation / head tracking | UDP | **`server_port + 1`** | OpenTrack 48-byte frame, ~60Hz |
| Control plane | TCP | **`server_port`** | Line-based negotiation protocol |
| Control data | UDP | **allocated by the server** | Packed control frame, ~60Hz |

Two independent connect actions, two independent lifecycles. The OpenTrack stream does not
negotiate — it just starts. The control-data stream cannot start until the TCP negotiation in
`tcp.md` has run to completion and the server has handed over a port.

The rotation frame carries **rotation only**: X, Y and Z go out as `0.0`, because the PoC drove Z
from a thumbstick and control values belong on the other channel.

`PoC.bkp` remains in the tree as a reference (`.bkp` keeps it out of the Kotlin source set). Its
sensor and networking code has now been ported; what has *not* been carried over is recentering
("Reset Rotation") and the translation integrator, neither of which applies to a rotation-only
stream.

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
and `kotlinx-coroutines-android` — the last drives the send loops and the TCP negotiation.

No permissions were added for the sensor work: `TYPE_GAME_ROTATION_VECTOR` needs none, and
`INTERNET` was already declared.

There is a `gradle/libs.versions.toml` present but the module declares versions inline; the
version catalog is not currently wired up.

### Manifest

`AndroidManifest.xml` declares `INTERNET` and `ACCESS_NETWORK_STATE` (used by the UDP
transmission), a single exported launcher `MainActivity`, a no-action-bar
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
│   ├── ControlType.kt           Registry of ALL types: uint8 codes, sizing, isAddable.
│   ├── Thumbstick.kt            2x2 self-centering stick. Raw pixels + normalized -100..100.
│   ├── Slider.kt                Latching 1-axis control. Holds currentValue in min..max.
│   ├── SwitchButton.kt          2-position latching lever. Holds isOn.
│   ├── ThreewaySwitch.kt        3-position latching lever. Holds a SwitchPosition.
│   ├── RegularButton.kt         Momentary push button. Holds isPressed.
│   └── PlaceholderButton.kt     An empty grid cell.
│
├── layout/                      What exists on the dashboard and where.
│   ├── GridSpec.kt              ROWS = 4, COLS = 8. Single source of truth.
│   └── UIManager.kt             State holder: owns the control list, add/delete, free-space math.
│
├── sensor/                      Device orientation.
│   ├── RotationSource.kt        SensorManager + listener + noise filter -> RotationSnapshot.
│   └── RotationSettings.kt      Global: rotationNoiseThreshold, set from App config.
│
├── net/                         Everything about transmission.
│   ├── ServerConfig.kt          Globals: server_ip, server_port, openTrackPort.
│   ├── OpenTrackPacket.kt       Pure function: six doubles -> 48 little-endian bytes.
│   ├── UdpSender.kt             Socket lifecycle and send. Knows nothing about payloads.
│   ├── RotationStreamer.kt      The ~60Hz loop, connect/disconnect, StreamState.
│   ├── control/
│   │   └── ControlSchema.kt     Field list, the JSON descriptor, and the binary frame.
│   └── tcp/
│       ├── ProtocolMessages.kt  The wire vocabulary. Half of a contract with the server.
│       ├── NegotiationState.kt  The client state machine from tcp.md.
│       └── StreamNegotiator.kt  Runs the negotiation, then the control-data stream.
│
└── ui/
    ├── DashboardScreen.kt       The grid: turns (row, col, span) into absolute placement.
    ├── ControlRenderer.kt       Tile chrome + the single model -> composable dispatch `when`.
    ├── OptionsButton.kt         The "..." overlay in the top-right corner + its dialog state.
    ├── theme/Theme.kt           AppColors palette + JoystickTheme (forced dark).
    ├── gestures/
    │   └── EditGesture.kt       Modifier.twoFingerHold — the "edit this tile" gesture.
    ├── dialogs/
    │   ├── EditControlDialog.kt   Delete / (disabled) reconfigure, for a real control.
    │   ├── AddControlDialog.kt    Type + size picker, for an empty cell.
    │   ├── OptionsMenuDialog.kt   The app menu, including connect/disconnect.
    │   ├── ServerConfigDialog.kt  IP + port entry, writes the net/ globals.
    │   └── AppConfigDialog.kt     App settings; currently the noise filter slider.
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

There is no ViewModel and no repository. `UIManager` is held by the Activity as a plain field, so it
survives recomposition (but **not** a configuration change or process death — see §9). Control
values are read directly off the model objects by the composables. The only coroutine work is
inside gesture and animation scopes, which Compose owns; nothing runs in the background.

### The control model

`ControlButton` is the abstract base for everything on the grid:

| Field | Meaning |
|---|---|
| `id` | Human-readable name (`throttle_v`, `switch_2`). Stable; used in layout config. |
| `controlType` | The [ControlType] entry, which carries the wire code and the sizing rules. |
| `type` | Machine-readable tag derived from `controlType` (`"thumbstick"`, `"slider"`, …). |
| `typeCode` | uint8 type code, derived from `controlType`. |
| `numericId` | uint8 identifying *this* control in a binary packet, or `-1` if unassigned. |
| `row`, `col` | Zero-based coordinate of the control's **top-left** cell. |
| `rowSpan`, `colSpan` | How many cells it covers. Default 1x1. |

### The two uint8 numbering schemes

Groundwork for the control payload. **Neither is transmitted yet** — they exist so both ends can
be written against fixed numbers.

**Type codes** live on `ControlType` and identify *what kind* of control something is:

| Type | Code |
|---|---|
| `PLACEHOLDER` | 0 |
| `THUMBSTICK` | 1 |
| `SLIDER` | 2 |
| `SWITCH` | 3 |
| `THREEWAY_SWITCH` | 4 |
| `BUTTON` | 5 |

These are an external contract: once a receiver is written against them they must not be
renumbered, and a removed type's code must not be recycled. `ControlType` now also holds
`PLACEHOLDER` — making it the registry for *all* types rather than just the addable ones — and an
`isAddable` flag that the add dialog filters on.

**Numeric ids** identify *which* control, and are allocated by `UIManager.nextNumericId()` as the
lowest free value in 0..255, probing the live list so a deleted control's number is reused.

Two properties worth being explicit about:

- **Placeholders get none.** They are never transmitted, and with most of a 32-cell grid empty they
  would otherwise consume most of the range for nothing.
- **They are only unique within a running session.** The same number can refer to a different
  control after an edit, so the receiver must be re-told the layout before it can trust one. That
  is the difference from the string `id`, which is stable for the control's whole life.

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

### Composition identity — why `key()` is load-bearing

This one caused a real bug, so it is worth stating as an invariant rather than a detail.

By default Compose identifies a composable by its **call-site position**, so in
`controls.forEach { … }` a tile is identified by its *index in the list*. But the list order is not
stable: `addControl` and `deleteControl` remove and append entries, so index 7 can be a slider one
moment and a placeholder the next. When a slot is reused for a different control, everything cached
in that slot is reused too — including `pointerInput`'s suspend block, which only restarts when its
**key** changes.

The symptom was dragging one slider moving a different one. `CustomSlider` keyed its
`pointerInput` on `orientation`, which every horizontal slider shares, so the key never changed on
reuse and the block went on calling the `onValueChange` lambda it had captured for the *previous*
slider. Every other control had the same latent defect via `pointerInput(Unit)`.

Three rules now hold, each closing a different hole:

| Rule | Where | Closes |
|---|---|---|
| Wrap each tile in `key(control.id)` | `DashboardScreen` | Slot reuse across *different* controls. This is the root fix. |
| Key `pointerInput` on the **model instance**, never `Unit` or a shared enum | every control, and `twoFingerHold` | A control deleted and re-added under the same generated id — same key, new object. |
| Wrap callbacks a long-lived gesture block captures in `rememberUpdatedState` | `CustomSlider` | Stale lambdas in general; the only control whose callback is hoisted rather than read off the model. |

The general lesson for anything added later: **a gesture handler must never capture a control
identity that its `pointerInput` key does not also track.**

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

## 6. Editing the layout at runtime

The grid can be rearranged on the device: a **two-finger tap-and-hold of ~1 second** on any tile
opens an edit dialog for it.

### The gesture — `ui/gestures/EditGesture.kt`

`Modifier.twoFingerHold` is attached to the **tile wrapper** in `DashboardScreen`, after the padding
(so the touch area matches the visible tile) and outside `RenderControlItem` (so it is a *parent* of
the control's own gesture handlers). It has to coexist with those handlers without either
interfering with the other, which it does in two ways:

1. **It listens on `PointerEventPass.Initial`.** That pass runs parent-before-child, so this
   modifier sees every event before the control does and can claim it first.
2. **It only wakes up on the second finger.** A single finger is a legitimate control input and is
   passed through untouched. The moment a second lands, the gesture starts *consuming* events — and
   consumption is what cleans up the interaction already in flight, because every existing detector
   treats a consumed event as a cancellation. The thumbstick springs back to centre and a held
   button releases with no extra wiring.

Three phases: idle until two fingers are down → `withTimeoutOrNull(1000)` over a loop that aborts if
a finger lifts (so *timeout* means success and a *return* means abort) → drain events until the last
finger leaves, so the release cannot be read as a tap by the control underneath.

Finger movement does not cancel the hold; only lifting does. Two fingers planted on a tile is
unambiguous, so also demanding they stay still would only make the gesture hard to trigger.
A `LongPress` haptic fires the instant the hold completes, before the dialog appears.

### Dialog on a real control — `ui/dialogs/EditControlDialog.kt`

Shows the control's type, id and footprint, then two actions:

- **Change configuration** — present but **disabled**, with "Not implemented yet" underneath.
- **Delete control** — removes it and hands its whole footprint back to placeholders, so a 2x2
  thumbstick becomes four separate empty cells.

Both actions sit in the dialog body rather than its button slots, because `AlertDialog` provides
only two slots and Cancel needs one.

### Dialog on an empty cell — `ui/dialogs/AddControlDialog.kt`

The tapped placeholder is the new control's **top-left anchor**; it grows right and down from there.
On confirm, every placeholder inside the new control's rectangle is removed and the control added.

Sizing is **type-aware** rather than a generic rowSpan/colSpan picker, because spans are not free
parameters on every type — `Thumbstick` hardcodes 2x2 and `Slider` derives its spans from a length
plus an orientation. `ControlType.Sizing` encodes the three cases:

| Sizing | Types | What the dialog asks | Offered when |
|---|---|---|---|
| `SINGLE_CELL` | switch, 3-way, button | nothing | always (the anchor is free by definition) |
| `FIXED_2X2` | thumbstick | nothing | a free 2x2 area exists at the anchor |
| `LENGTH` | slider | orientation + length | ≥2 free cells in a row or column |

Unavailable types are greyed out **with the reason shown** ("Needs a free 2x2 area") rather than
hidden, so the constraint is visible instead of mysterious.

### The free-space math — `UIManager`

Placeholders count as free space; real controls and the grid edges block. The important subtlety is
that **width and height trade off against each other** — a region might allow 1x8 or 4x1 but not
4x8 — so there is no single "maximum size":

- `maxColSpanAt(row, col)` — the run of free cells to the right of the anchor.
- `maxRowSpanAt(row, col, colSpan)` — the tallest rectangle that is entirely free **at that width**.
  The caller picks a width first, and the user's chosen height is re-clamped whenever the width
  changes. In the dialog this is why switching a slider's orientation re-clamps its length rather
  than silently keeping a length that no longer fits.

### The covering invariant

Every cell of the grid is covered by exactly one control: real controls cover their whole span, and
every unclaimed cell holds its own 1x1 `PlaceholderButton`. `initializeEmptyGrid`, `addControl` and
`deleteControl` all preserve it. That is what lets "is this cell free?" be a single lookup, and lets
a deleted control's footprint be handed straight back to placeholders. Deleting a *placeholder* is a
deliberate no-op — it would punch a hole in the invariant and leave a cell rendering nothing.

### Generated ids

`UIManager.nextId` produces `switch_1`, `switch_2`, … from `ControlType.idPrefix`, probing the live
list for the first free number rather than keeping a counter field. So ids stay unique regardless of
what has been deleted, and a freed number is reused instead of climbing forever. Coordinate-based
ids (`switch_2_3`) were the alternative and were rejected: the id is what the PC receiver keys on,
so it must not change if a control is ever moved.

---

## 7. The options menu and server configuration

### The "..." overlay — `ui/OptionsButton.kt`

A small semi-transparent button pinned to the **top-right corner of the screen**, painted over
whatever control occupies that cell. It is emitted *after* `DashboardScreen` inside a `Box` in
`MainActivity`, which puts it last in the parent — so it both paints on top and wins the hit test
against the tile underneath, rather than competing with that tile's own gestures.

It owns which overlay dialog is open via a private `OpenDialog` enum, so the menu and the server
form **swap** rather than stacking.

### The menu — `ui/dialogs/OptionsMenuDialog.kt`

| Entry | State | Notes |
|---|---|---|
| Server configuration | **enabled** | IP and base port |
| Connect to server | disabled | The *negotiation* channel on `server_port` |
| Connect to OpenTrack / Disconnect | **enabled** when configured | Starts the rotation stream on `server_port + 1`; shows live status |
| App configuration | **enabled** | Currently the noise filter |
| Profile management | disabled | |

The two connection entries are deliberately **not** merged: they are different destinations on
different ports serving different purposes. Only one of them works today.

Connect/disconnect acts in place and leaves the menu open, so its status line ("Streaming rotation
to 192.168.1.5:4243", or a failure message in the error colour) updates where you are looking.
Disconnect stays available even if the server config has since been cleared.

Disabled entries are dimmed and shown with "Not implemented yet" rather than hidden, so the menu's
intended shape is visible and entries do not shuffle around as they get built.

### App configuration — `ui/dialogs/AppConfigDialog.kt`

Titled "App config". Currently holds one setting, the **OpenTrack noise filter** (0–1° over 51
stops, matching the PoC's `SeekBar`). Settings here apply **live** rather than on a Save button —
the noise filter is tuned by watching its effect, and a commit step would make it much harder to
dial in.

### Server configuration — `ui/dialogs/ServerConfigDialog.kt` and `net/ServerConfig.kt`

Two globals hold the transmission target:

```kotlin
var server_ip   by mutableStateOf("")   // empty until configured
var server_port by mutableIntStateOf(0) // 0 means "not configured"
```

They are named to match `PoC.bkp` on purpose, so the working networking code there can be ported
with its references intact. They are Compose state rather than plain fields, so any future status
line or connection indicator updates the moment they change. **Nothing reads them yet.**

The dialog holds edits in local state and commits only on Save, so cancelling leaves the current
configuration untouched; the fields are seeded from the globals, making it an edit form rather than
a blank one on second use. Validation is deliberately shallow — the host must be non-blank, and the
port must parse into **1..65534**, not 1..65535: the rotation stream always uses `port + 1`, so a
base of 65535 would put it on 65536, which is not a port. The dialog states the derived OpenTrack
port outright rather than letting it be discovered from a packet capture.

The address is **not resolved** here: that needs a network round trip and belongs to the connect
step, not to typing a value into a box.

Being globals, both values are lost when the process dies. Persisting them is part of the settings
work still to come.

---

## 8. Rotation capture and the OpenTrack stream

Ported from `PoC.bkp`. This is the first part of the app that does I/O.

```
GAME_ROTATION_VECTOR  (SENSOR_DELAY_GAME, on a dedicated HandlerThread)
   → getRotationMatrixFromVector → getOrientation
   → radians to degrees, normalized to ±180
   → noise filter: commit an axis only if it moved further than the threshold
   → @Volatile RotationSnapshot
                    ↓ read
~60 Hz coroutine on Dispatchers.IO
   → buildOpenTrackPacket(0, 0, 0, yaw, pitch, roll) → 48 bytes little-endian
   → DatagramSocket.send → server_ip : server_port + 1
```

### The sensor — `sensor/RotationSource.kt`

`TYPE_GAME_ROTATION_VECTOR`: drift-corrected and, unlike the plain rotation vector, free of
magnetometer input, so nearby metal does not throw it off.

Two deliberate deviations from the PoC:

- **Callbacks go to a dedicated `HandlerThread`**, not the main looper. The UI thread now drives a
  whole dashboard of touch controls at 60fps and should not also do matrix maths at sensor rate.
- **The reading is published as one immutable `RotationSnapshot`**, not three `@Volatile` floats.
  Three separate fields could be read across an update and mix yaw from one sample with pitch from
  the next.

> **Known caveat — landscape axes.** `SensorManager.getOrientation` reports angles relative to the
> device's *natural* orientation. The PoC ran unlocked; this app is locked to `USER_LANDSCAPE`, so
> pitch and roll are effectively swapped versus the PoC's output, and the two permitted landscape
> directions invert their signs relative to each other. The maths is a **verbatim port on purpose**
> so there is a known-good reference to tune against; the fix, when needed, is
> `remapCoordinateSystem` driven by the display rotation. Guessing at it now would be
> indistinguishable from a sensor bug.

The noise filter is a deadband: an axis only updates once it has moved further than
`rotationNoiseThreshold` degrees from its last committed value, which stops a stationary phone
jittering the stream. At the default of `0` every sample passes, matching the PoC. The threshold is
read once per event, so changing it mid-event cannot split a sample. Range 0..1° over 51 stops,
matching the PoC's `SeekBar`.

### The packet — `net/OpenTrackPacket.kt`

> Exactly **48 bytes**: six IEEE-754 doubles, **little-endian**, in the order
> **`[X, Y, Z, Yaw, Pitch, Roll]`** — translations in centimetres, rotations in degrees.

Little-endian is not a preference: OpenTrack runs on x86/x64, and the wrong byte order produces
plausible-looking garbage rather than an error. Kept as a pure function with no I/O so it can be
reasoned about — and verified — independently of sockets, sensors and lifecycle. See §11.

X, Y and Z are always `0.0`.

### The stream — `net/RotationStreamer.kt`

`connect()` derives the port itself rather than taking one, because there is exactly one correct
answer (`server_port + 1`) and it should not be possible to pass the wrong one. The target is
captured once at connect time, so editing the server config mid-stream cannot retarget a running
loop halfway through — reconnecting is what applies a new address.

Send failures are swallowed. UDP is fire-and-forget; a transient drop must not stall a real-time
stream, and a genuinely wrong address simply goes nowhere, which is the protocol working as
intended. The consequence worth knowing: **a successful "connect" proves nothing about anything
listening at the other end.** It only means the address resolved and a local socket opened.

Errors that *are* surfaced, via `StreamState.Failed` in the menu: server not configured, no rotation
sensor on the device, and address resolution or socket failure at connect.

### Lifecycle

`connect`/`disconnect` express the **user's intent**, which outlives backgrounding.
`onForeground`/`onBackground` — driven from `MainActivity.onResume`/`onPause` — start and stop the
actual work. While backgrounded the sensor is released and the loop stops (a real battery saving),
but the intent is remembered, so returning to the app resumes streaming without reconnecting.
`onDestroy` calls `shutdown()`, which also cancels the coroutine scope.

---

## 9. The control plane and the control-data stream

Implements the state machine in **`tcp.md`**, which is the authoritative protocol document and
the contract the server must match. This section covers only how the app realises it.

### Shape — one linear coroutine, not an event dispatcher

`StreamNegotiator` writes the whole protocol as **straight-line code with suspending waits**,
because the protocol is strictly sequential: every step waits for one specific reply before the
next. The result reads like the flow in `tcp.md`, and each retry/timeout rule sits at the step it
governs instead of being scattered across event handlers.

A second coroutine does nothing but read TCP lines into a `Channel`. That split is what makes
`ORPHANED` cheap: reaching end-of-stream **is** the orphan signal — there is no other way to learn
a TCP peer has gone without writing to it — so the reader cancels the session and every suspended
wait unwinds at once.

`awaitLine(timeout, predicate)` discards non-matching lines. Safe precisely because the protocol is
sequential: at any point exactly one reply is expected and anything else is stale or unsolicited.

### The schema step — an addition to the original spec

`tcp.md` originally went straight from `PORT_CONFIRMED` to the readiness query. `SENDING_SCHEMA`
was inserted between them because the data frame is a packed binary blob with **no per-field tags**
— which is what keeps it to 15 bytes — so the server can only decode it if told the field order and
sizes first. Placing it before the readiness query means "are you ready?" carries its natural
meaning: *ready to receive the layout I just described.*

### The frame

Header is `version:u8, fieldCount:u8, sequence:u16`, then fields packed with no padding, all
little-endian to match the OpenTrack frame. The sequence number wraps and exists so the server can
spot drops and reordering, which UDP guarantees neither way.

One control is not always one field: a **thumbstick contributes two** (x, y). Hence the schema is a
flat list of *fields*. Ordering is by owning control's numeric id then axis — deterministic, not
dependent on list insertion order. Full layout and a worked example are in `tcp.md` §4.

This is what forced a model change: `Thumbstick` stored only raw pixel offsets, and normalization
to −100..100 lived in the composable, because the travel limit depends on the tile's measured size.
The gesture handler now writes `normalizedX`/`normalizedY` back to the model — it computes that
limit anyway to clamp the drag — and the readout reads them too. **One derivation, so the display
can never disagree with the wire.**

### The snapshot rule, and its consequence

A `ControlSchema` is built once at negotiation time and holds references to the exact control
objects it described. Controls added later are not streamed; controls deleted later keep reporting
their last value. The frame layout the server was told about must not change underneath it, so
**editing the dashboard requires a reconnect to take effect.** This is a real limitation, recorded
in `tcp.md` §6, not an oversight.

### Failure handling

| Situation | State | Action |
|---|---|---|
| Cannot connect / no `HELLO_ACK` / no port offer | `INITIAL` | Reason in `statusMessage`; nothing to tear down server-side |
| Test payloads unanswered, or `PORT_FAILED` | `PORT_FAILED` | Send `STOP` so the server frees the port immediately rather than waiting out its own timeout |
| Schema or readiness query unanswered | `STREAM_STOPPING` | Send `STOP`, drop TCP, reset |
| TCP drops at any point | `ORPHANED` | Stop UDP, clean up |
| Server offers `server_port + 1` | `INITIAL` | **Rejected** — the rotation stream already owns it, and two frame formats on one port would interleave |

The terminal state stays readable so the menu can show what happened; the machine is functionally
at `INITIAL` with no sockets and no intent.

### Teardown does not join

`stopSession` cancels the coroutines but deliberately **does not wait** for them. Cancellation
alone cannot interrupt a thread parked in a blocking socket call — `Socket.connect` can sit there
for the full 5s timeout — so joining from the main thread would risk an ANR every time the user
disconnects during a slow connect. Closing the socket is what actually unblocks that thread; the
cancelled coroutine unwinds on its own, and any write it attempts on the way out is absorbed by
`send`'s `runCatching`.

### Backgrounding renegotiates

Unlike the OpenTrack stream, which simply restarts, a TCP session **cannot resume**: the server
frees the allocated UDP port on teardown, so `onResume` runs the full handshake from the beginning.
Intent survives; the session does not.

---

## 10. Not implemented yet

| Item | Current state | What's needed |
|---|---|---|
| **The server side** | Nothing exists. The app implements its half of `tcp.md` and has never spoken to a real peer. | Write `server-program` against `tcp.md`, which is now the full contract including the wire vocabulary and frame layout. |
| **Live re-negotiation on layout change** | The schema is a snapshot; controls added after connecting are not streamed, and deleted ones keep reporting their last value. | Detect a layout change while `STREAMING` and either resend `SCHEMA` or force a reconnect. See `tcp.md` §6. |
| **Control labels** | No control carries a display name; tiles show only a numeric readout. | Add a `label` field to `ControlButton` and render it. Matters most for the button and switches, whose function is not visually self-evident. |
| **Reconfiguring a control** | The "Change configuration" action exists in the edit dialog but is disabled. | Decide what is editable per type (slider range and length, ids, labels) and reuse `AddControlDialog`'s size logic. |
| **Moving a control** | Not possible; a control can only be deleted and re-added elsewhere. | Drag-to-move, reusing `canPlace` — but note the id must follow the control, since the receiver keys on it. |
| **Layout persistence** | Layout edits are lost on restart; `initializeEmptyGrid()` always rebuilds the default. | `configToJson()` is the start of a serialization format; `UIManager` is the seam for loading one back. |
| **Profile management** | Menu entry exists but is disabled. | Undefined — no decision yet on what it covers. |
| **Authentication** | `willzed` identifies the client; it does not authorize it. Anything that speaks the protocol is accepted. | Undecided whether it matters on a LAN. |
| **Recentering rotation** | Not ported. The PoC's "Reset Rotation" captured the current angles as offsets so the pose became `(0,0,0)`. | Deliberately skipped. `RotationSource` is where the offsets would go back. |
| **Landscape axis remapping** | Angles are relative to the device's natural orientation, so pitch/roll are swapped versus the PoC. | `remapCoordinateSystem` from the display rotation — see the caveat in §8. Needs on-device tuning. |
| **Settings persistence** | `server_ip`, `server_port` and `rotationNoiseThreshold` are process-lifetime globals. | Back them with `SharedPreferences` or DataStore so they survive a restart. |
| **State survival** | `UIManager` is a plain Activity field. | Layout edits and control values are lost on configuration change or process death. A `ViewModel` or `rememberSaveable` would fix it if that matters. |
| **Uniform value access** | `ControlSchema` dispatches on concrete type to build its fields; there is still no common accessor on `ControlButton`. | Only worth doing if something other than the schema builder needs it. |
| **Sub-unit slider precision** | Values are sent as rounded integers, so a slider ranged much narrower than 1 unit quantizes. | The `scale` field in the schema exists for exactly this; nothing sets it to anything but 1 yet. |

Every control type now has a working implementation. Adding a *new* one means four steps: a model
in `model/`, a composable in `ui/controls/`, one branch in the `when` in `ControlRenderer.kt`, and
an entry in `ControlType` so it appears in the add dialog.

---

## 11. The parked proof of concept — `PoC.bkp`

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

## 12. Verification

`./gradlew :app:assembleDebug --offline` completes with no errors or warnings, producing
`app/build/outputs/apk/debug/app-debug.apk`. All 39 source files compile into the expected package
structure.

### What has actually been checked

**The OpenTrack wire format.** The `ByteBuffer` call sequence used by `buildOpenTrackPacket` was
run standalone on the JVM and the bytes inspected. It produces exactly 48 bytes, and
`yaw = 1.0` encodes as `00 00 00 00 00 00 F0 3F` — little-endian `0x3FF0000000000000` — confirming
both the byte order and that `ByteBuffer.order()` is honoured by `putDouble`. Reading the buffer
back little-endian recovers `X, Y, Z, Yaw, Pitch, Roll` in order. This matters because a byte-order
mistake here produces plausible-looking garbage on the receiver rather than an error.

**The control frame layout.** The same standalone approach applied to a frame matching the default
grid: 7 fields, 15 bytes. Writing `version=1, fieldCount=7, sequence=258`, thumb `(-100, 75)`,
throttle `0`, pitch `-100`, button `1`, switch `0`, three-way `-1` produces

```
01 07 02 01 9C FF 4B 00 00 00 9C FF 01 00 FF
```

Sequence 258 encodes as `02 01` and `-100` as `9C FF`, both little-endian; the signed `i8` `-1` is
`FF`; the buffer position after all writes equals `frameBytes`; and reading each field back at the
offset the schema advertises (4, 6, 8, 10, 12, 13, 14) recovers every value. This matters because
mixing 1- and 2-byte fields in one packed buffer misaligns silently — the server would decode
plausible numbers from the wrong bytes.

**The free-space math**, hand-checked against the default layout: 19 free cells, and from the empty
cell at (0, 5) `maxColSpanAt` = 3 (c5-c7), `maxRowSpanAt(colSpan=1)` = 3 (r0-r2, blocked by
`pitch_h` at r3), and a 2x2 thumbstick fits. Both span loops terminate at the grid edge because
`isCellFree` returns false for off-grid coordinates.

### What has not

**Everything else is a compile-level check.** Nothing below has been exercised on a device or
emulator, and the sensor and networking paths in particular cannot be meaningfully tested without
hardware and a receiver:

- **the entire TCP negotiation.** No server exists, so not one message in `tcp.md` has ever been
  exchanged with a real peer. Every timeout, retry count and state transition is untested. This is
  the largest untested surface in the project by far, and the first thing a `server-program` will
  expose;
- **the rotation stream end to end** — whether OpenTrack actually receives and interprets the
  frames, and whether the sensor produces sensible angles at all;
- **the landscape axis behaviour** described in §8, which is the single most likely thing to be
  wrong and is expected to need tuning;
- the noise filter's feel at non-zero thresholds;
- connect/disconnect across backgrounding and returning;
- the touch behaviour of the three discrete controls (flick direction, third-of-tile mapping,
  press/release edges);
- the two-finger hold — in particular whether consuming on `PointerEventPass.Initial` really does
  cancel the underlying control's in-flight gesture in every case;
- how the dialogs lay out in landscape on a real screen, and whether the IME covers the server
  configuration fields;

- the touch behaviour of the three discrete controls (flick direction, third-of-tile mapping,
  press/release edges);
- the two-finger hold — in particular whether consuming on `PointerEventPass.Initial` really does
  cancel the underlying control's in-flight gesture in every case;
- how the dialogs lay out in landscape on a real screen, and whether the IME covers the server
  configuration fields;
- **the cross-linked slider fix.** The cause was identified by reading the code, not by reproducing
  the fault under a debugger, so confirming it on the device is the real test: two horizontal
  sliders in the same row should now move independently, and should stay independent after adding
  and deleting other controls (which is what reorders the list and triggers slot reuse).

There are no unit tests; the module declares only `androidTestImplementation` and has no test source
set, so `UIManager`'s placement logic is not covered by anything automated.

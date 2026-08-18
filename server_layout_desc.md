# Dashboard Layout Specification — for the server's layout builder

**Audience:** whoever implements the layout builder module in `server-program`.
**Scope:** everything needed to author a dashboard on the PC and push it to the Android app.
**Status:** implemented on both sides. This page remains the contract; where an
implementation disagrees with it, the implementation is wrong.

This document is self-contained. Everything the builder needs — the screen model, the control
catalogue, the JSON format, the validation rules, the message exchange, and the binary frame
that results — is here. Nothing else has to be read.

---

## 1. What the builder is producing

The Android app ("the app") is a touch control surface: a phone or tablet held in landscape,
showing a fixed grid of virtual joystick controls — thumbsticks, sliders, switches, buttons.
The operator drives them with their fingers, and their values are streamed back to the PC over
UDP at about 60 frames per second.

Today the app decides its own dashboard. This specification moves that decision to the PC: the
server sends a **layout description**, a single line of JSON, and the app rebuilds its screen
from it. The builder module is the tool that produces that JSON.

Once the layout is applied, the set of controls on screen determines exactly what the UDP data
frames contain — field order, sizes and byte offsets all follow mechanically from the layout
(§8). So the builder is not only designing a screen; it is defining the wire format for the
whole session.

**What the layout does not cover:** it carries no control *values* (those are in the UDP
frames) and no *output mapping* — which key, axis or gamepad button a control ends up driving
on the PC. Output mapping is entirely a server-side concern and the app never needs to know
about it. The `id` of each control is the handle the server maps against.

---

## 2. The screen model

### The grid

The app's screen is divided into a fixed grid, **4 rows by 8 columns — 32 cells**. This is a
compile-time constant in the app. It cannot be changed by a layout, and a layout that claims
any other dimensions is rejected outright.

```
        c0      c1      c2      c3      c4      c5      c6      c7
      +-------+-------+-------+-------+-------+-------+-------+-------+
  r0  |       |       |       |       |       |       |       |       |
      +-------+-------+-------+-------+-------+-------+-------+-------+
  r1  |       |       |       |       |       |       |       |       |
      +-------+-------+-------+-------+-------+-------+-------+-------+
  r2  |       |       |       |       |       |       |       |       |
      +-------+-------+-------+-------+-------+-------+-------+-------+
  r3  |       |       |       |       |       |       |       |       |
      +-------+-------+-------+-------+-------+-------+-------+-------+
```

Rows and columns are **zero-based**. Row 0 is the top, column 0 is the left.

The grid always fills the whole screen: a cell is 1/8 of the display width by 1/4 of its
height. On a 16:9 landscape display that makes a cell very close to square, so a builder canvas
drawn with square cells is an accurate preview. There is no scrolling and no second page — 32
cells is all there is.

### Placement

A control is positioned by the **row and column of its top-left cell**, and it grows right and
down from there according to its footprint. A control occupying rows 0–1 and columns 0–1 is
described as `row: 0, col: 0` with a 2×2 footprint.

Two rules govern placement, and both are strict:

- **The whole footprint must be inside the grid.** `row + rowSpan <= 4` and `col + colSpan <= 8`.
- **No two controls may overlap.** Not by a single cell.

Cells that no control claims are filled automatically by the app with empty placeholder tiles.
The builder does **not** describe empty cells — it simply leaves them out, and the app fills
them. Sending an explicit "empty" control is an error (§5).

### Design constraints worth knowing

- **The app is locked to landscape.** The operator can flip between the two landscape
  directions but never into portrait, so the grid's orientation never changes under a layout.
- **The top-right corner is partly obscured.** A small semi-transparent "..." button — the
  app's own options menu — is painted over the top-right corner of the screen, roughly a third
  of the cell at `row 0, col 7`. Anything placed there is still usable but partially covered.
  Avoid putting a critical control at `(0, 7)`; a placeholder or something forgiving is the
  better choice.
- **Each tile draws its own numeric readout** in its bottom-left corner in small text, showing
  the value the control is currently sending. The builder does not control this and does not
  need to leave room for it.
- **Tiles have a small gutter** (a few device pixels) between them, so neighbouring controls
  never visually touch. Nothing to account for in the layout.

---

## 3. The control catalogue

Seven types exist. Six can be placed in a layout; the seventh is the app's internal empty
cell and must never appear in one.

| `type` | `typeCode` | Footprint | Latching? | Emits |
|---|---|---|---|---|
| `thumbstick` | 1 | **always 2×2** | no — springs back to centre | two values, x and y, each over its own range (default −256..256) |
| `slider` | 2 | `size` along its axis, 1 across | yes — keeps its position | one value, `min`..`max` |
| `switch` | 3 | 1×1 | yes | one value, 0 or 1 |
| `threeway_switch` | 4 | 1×1 | yes | one value, −1, 0 or +1 |
| `button` | 5 | 1×1 | **no — momentary** | one value, 1 while held, 0 otherwise |
| `sensor` | 6 | 1×1 | yes — follows the device | **three** values: yaw, pitch, roll |
| `placeholder` | 0 | 1×1 | — | nothing; never transmitted |

**The `typeCode` numbers are a frozen contract.** They appear in the binary frame descriptor
and identify what kind of control a value came from. They are never renumbered, and the code of
a removed type is never reused.

### `thumbstick`

A two-axis self-centering analog stick, like the left stick on a gamepad. Always occupies a 2×2
block; there is no other size.

Its travel is **square, not circular** — x and y are clamped independently, so the thumb reaches
the corners and both maxima together is a reachable position. It springs back to the centre of
its range the instant the finger lifts, or if the gesture is interrupted.

**Each axis has its own range**, set by `xMin`/`xMax` and `yMin`/`yMax`, defaulting to
**−256..256**. The two are independent: a stick may be −1000..1000 horizontally and 0..500
vertically.

> **A spring-return control rests at the CENTRE of its range, not at 0.** With a range of
> 0..500 the resting value is 250. Symmetric ranges avoid the surprise, and are the default
> for that reason.

It is the only control that produces **two** values. In the data frame it contributes two
fields, x then y, both signed and both ranged −100..100:

- **x**: `xMin` left, `xMax` **right**.
- **y**: `yMin` down, `yMax` **up**. Note this is inverted relative to screen coordinates —
  pushing the stick up gives the higher number, which is what an operator expects.

### `slider`

A one-dimensional latching axis: throttle, trim, flap position. It keeps its value when
released, which is the essential difference from the thumbstick.

It runs either `HORIZONTAL` or `VERTICAL` and takes a length in cells:

- `VERTICAL` → footprint is `size` rows tall by 1 column wide. **Maximum size 4** (the grid is
  4 rows).
- `HORIZONTAL` → footprint is 1 row tall by `size` columns wide. **Maximum size 8.**
- **Minimum size 2** either way. A one-cell slider has no usable travel and is rejected.

For a vertical slider the **top** of the rail is `max` and the bottom is `min`. For a horizontal
one the **right** end is `max`. Touching anywhere on the rail jumps the knob straight to that
point — it is absolute, not a relative drag — and every slider starts the session at **0**,
regardless of its range.

`min` and `max` default to −100 and 100 and may be overridden, subject to the integer rule in
§6.

### `switch`

A two-position latching lever in a single cell. Up is on, down is off, and it starts **off**.
Emits **1** on and **0** off.

It can be operated two ways: a short vertical flick throws the lever in that direction, or a
tap anywhere on the tile toggles it.

### `threeway_switch`

A three-position latching lever in a single cell, with detents at up, middle and down. It starts
in the **middle**. Emits **+1** up, **0** middle, **−1** down.

The interaction is absolute: whichever vertical third of the tile the operator touches is the
detent the lever moves to.

### `button`

A momentary push button in a single cell — the only non-latching discrete control. Emits **1**
while held and **0** the instant the finger lifts. It also returns to 0 if the press is
interrupted (the app is backgrounded mid-press, the finger slides off the tile, the system
steals the gesture), so it cannot get stuck reporting 1.

### `sensor`

A single cell driven by the **device's own orientation** — the same rotation data the app
otherwise forwards to OpenTrack. It is the only 1×1 control that contributes more than one
field, and the only control whose value does not come from a finger.

**What it puts on the wire is an axis position, not an angle.** Each of the three fields is
an `i16` spanning the **full range, −32768..32767**. 0° sits at axis centre and ±180° reaches
the ends, mapped linearly. The angles survive only as the needle display on the tile; nothing
downstream ever sees a degree.

The mapping is applied to the **float** sensor reading and rounded once, at the end.
Quantising to whole degrees first would leave 360 distinct positions instead of 65536.

Fields are named `<id>.yaw`, `<id>.pitch` and `<id>.roll`, at axis 0, 1 and 2.

**Noise filtering is shared, not separate.** The values come from the same filtered snapshot
the OpenTrack stream uses, so both are smoothed by the app's existing rotation noise
threshold and a change to that setting affects both at once.

**Double-tap re-centres it.** The current pose becomes the new zero on all three axes, and
values are then the arc from that pose, wrapped through ±180. This is the same idea as
OpenTrack's "Center": the operator picks a comfortable neutral rather than being tied to
whatever magnetic north happens to be. A single tap does nothing, deliberately — a stray
touch while reaching for a neighbouring control must not move the datum.

**The sensor runs whenever the control is on screen**, not only while something is
connected — the needles have to move and the streamed values have to be real. Internally
the reading subscription is reference-counted, because the OpenTrack stream and a sensor
control are independent consumers with unrelated lifetimes; whichever finishes first must
not switch the sensor off underneath the other. It is released while the app is
backgrounded, which is a meaningful battery saving.

**At most one per layout.** There is only one device orientation, so a second would stream
identical values under another name. Two is `DUPLICATE_SENSOR` (§7).

**It disables OpenTrack forwarding.** While one is on the dashboard the app greys out its
"Connect to OpenTrack" entry and explains why, and stops the stream if it was already
running. Nothing technical prevents doing both from one sensor — this is a deliberate
product rule, not a constraint.

#### A consequence worth knowing: pitch uses half its range

All three axes use the same ±180° → full-scale mapping. Yaw and roll genuinely span ±180,
but Android's `getOrientation` gives **pitch only ±90**, so in normal use pitch reaches only
about half of its axis (±16384) and never the ends.

It is not as lopsided as it first looks: after a re-centre the value is `pitch − datum`, and
since both lie within ±90 the difference can legitimately span the full ±180. So pitch does
reach full scale — just only when re-centred near an extreme, not when held level.

The uniform rule was chosen for predictability: one rule for all three axes, and a value
that means the same thing on every axis. Two alternatives were considered and rejected:

- **Per-axis full scale** (pitch ±90 → full range). Every axis would use its whole range,
  at the cost of the axes no longer being comparable — the same number would mean a
  different rotation depending on which axis it came from.
- **Scale on the receiver.** The server already scales every axis from the `min`/`max` in
  the frame descriptor, so declaring pitch as ±16384 there would stretch it to full
  deflection without touching the app. Rejected only because it makes the wire value and
  the declared range disagree about what ±180 means.

Either remains available later without a frame-version change, since both are purely a
question of what `min`/`max` the descriptor declares.

### `placeholder`

The app's own empty cell. It holds no value, is never transmitted, and gets no numeric id. The
app generates one for every cell a layout does not claim.

**A layout must never contain a control of this type.** It is listed here only so the builder's
type registry stays complete and so `typeCode` 0 is never reused for something else.

---

## 4. Identifiers

Every control carries two identifiers, and they do different jobs.

### `id` — the stable, human-readable name

A string like `throttle_v` or `fire_btn`. This is what a person reads, and it is what the server
should key its **output mapping** against, because it is the identifier that stays meaningful
across sessions and layouts.

Rules:

- **Unique within the layout.** Two controls sharing an `id` is a hard error, not something the
  app de-duplicates. The app uses the id internally to keep each tile's touch handling bound to
  the right control, and a duplicate would cause one control's gestures to drive another.
- 1 to 32 characters, from `A–Z a–z 0–9 _ -`. No spaces, no dots, no other punctuation.
- Not blank.

The dot is excluded deliberately: the app appends `.x` and `.y` to a thumbstick's id when naming
its two fields, so a dot inside an id would make those names ambiguous.

### `numericId` — the compact, per-session number

An integer **0–255**, unique within the layout. This is the number that identifies a control in
the binary data frame, where a full string id would be far too expensive to send 60 times a
second.

**The server assigns these**, in the layout, and the app honours them exactly — it does not
renumber, compact or reorder them. That is the point: the server knows what every field in
every frame refers to before the first frame arrives.

- They need not be contiguous or sorted. `{0, 7, 200}` is a perfectly good set.
- They **do** determine field order in the data frame — fields are sorted by numeric id (§8) —
  so assigning them in a sensible order makes the frame easier to reason about.
- They are meaningful **only for the current session**. If the operator edits the dashboard on
  the phone (§9), a number can end up referring to a different control. The string `id` is the
  identity that survives; the numeric id is a per-session shorthand.

A practical convention: assign `0, 1, 2, …` in the order the controls appear in the builder's
list. Nothing requires it, and it makes the resulting frame trivially readable.

---

## 5. The message exchange

### Wire format

The layout travels on the app's **control channel**: a TCP connection the app opens to the
server, carrying **newline-delimited UTF-8 text, one message per line, space-separated tokens**.
The first token is the verb.

### Where the layout goes

The layout exchange happens immediately after the app is accepted, and **before** anything about
the data stream is negotiated. The surrounding messages belong to the existing stream
negotiation and are shown only to fix the position of the layout exchange:

```
  App    → HELLO willzed              (app identifies itself)
  Server → HELLO_ACK                  (server accepts it)

  Server → LAYOUT {json}              ← specified here
  App    → LAYOUT_ACK                 ← specified here
                                        (or LAYOUT_REJECTED <code> [detail])

  App    → REQUEST_STREAM             (the data-stream negotiation continues
  Server → PORT <n>                    from here, unchanged)
  …
```

It sits before the port request because everything downstream depends on which controls exist:
the numeric ids in the frame, the field count, the frame size, every byte offset. Applying the
layout first means the frame description the app later sends back is derived from the server's
own layout by construction, so the two cannot disagree.

### The server must always answer `HELLO_ACK` with one of two messages

| Message | Meaning |
|---|---|
| `LAYOUT {json}` | Replace the app's dashboard with this. |
| `NO_LAYOUT` | I have no layout to push; keep whatever you have. |

There is no third option, and silence is not one of them. If neither arrives, the app waits
**5000 ms**, then keeps its existing dashboard and carries on with the negotiation. That
fallback exists so that a server which does not implement this specification still connects — it
is not a normal path, and it costs a five-second stall on *every* connect. **Always send one of
the two.**

### The app answers exactly once

| Message | Meaning |
|---|---|
| `LAYOUT_ACK` | Validated and applied. The dashboard now matches what was sent. |
| `LAYOUT_REJECTED <code> [detail]` | Nothing was applied. The previous dashboard is still on screen. |

**Application is atomic.** The app validates the entire payload before touching the screen, so a
rejected layout leaves the dashboard exactly as it was. There is no partial application and no
half-built screen.

**A rejection is not fatal to the session.** The app carries on to `REQUEST_STREAM` using its
existing dashboard, and the frame description it eventually sends will describe *that* dashboard
— not the one the server tried to push. A server that cannot work with a layout it did not
design should send `STOP` when it receives `LAYOUT_REJECTED` and end the session cleanly, rather
than streaming against a screen it does not know.

### No retries

This is a **single round trip with no retransmission on either side**. The control channel is
TCP and delivers; the app applies the layout and answers once. Do not resend `LAYOUT` while
waiting for the answer — a second layout arriving mid-validation is treated as a protocol error
and the session is torn down.

### Timing summary

| Parameter | Value |
|---|---|
| App's wait for `LAYOUT` or `NO_LAYOUT` after `HELLO_ACK` | 5000 ms |
| Server's wait for `LAYOUT_ACK` / `LAYOUT_REJECTED` | recommend 5000 ms |
| Retries | none, either direction |

---

## 6. The JSON payload

One line of UTF-8: the verb `LAYOUT`, one space, then a JSON object.

**It must be a single line.** No raw newlines anywhere, including inside string values. The app
reads the control channel line by line, so an embedded newline does not produce a parse error —
it produces two truncated messages and a desynchronized channel that will hang the session.
Escape as `\n` if a value ever needs one.

There is no hard length limit. A maximal 32-control layout is a few kilobytes; keeping the whole
message under 16 KB is a sane self-imposed ceiling.

### The envelope

```json
{"version":1,"name":"Cockpit A","grid":{"rows":4,"cols":8},"controls":[ … ]}
```

| Key | Required | Type | Meaning |
|---|---|---|---|
| `version` | yes | int | Layout format version. Currently **1**. |
| `name` | no | string | Human-readable name for the layout. No protocol meaning; the app may display it. |
| `grid` | yes | object | `{"rows":4,"cols":8}` — the grid the layout was authored against. |
| `controls` | yes | array | The controls to place. May be empty. |

`grid` **must** be exactly `{"rows":4,"cols":8}`. It is required not because the app can adapt —
it cannot — but so that a builder authored against a different grid fails with one clear error
instead of a scatter of out-of-bounds failures on individual controls.

`"controls":[]` is legal and means an **entirely empty dashboard**: every cell becomes a
placeholder. It is the way to clear the screen, not a malformed payload.

The **order of the `controls` array does not matter**. Placement is absolute, and the data frame
is ordered by `numericId`, so nothing depends on array position.

### The control object

```json
{"id":"throttle_v","type":"slider","numericId":1,"row":0,"col":4,
 "orientation":"VERTICAL","size":3,"min":-100,"max":100}
```

**Keys on every control:**

| Key | Required | Type | Rules |
|---|---|---|---|
| `id` | yes | string | Unique. 1–32 chars from `A–Z a–z 0–9 _ -`. |
| `type` | yes | string | One of the five placeable tags in §3. Authoritative. |
| `typeCode` | no | int | The code from §3. If present it **must** agree with `type`. |
| `numericId` | yes | int | 0–255, unique within the layout. |
| `row` | yes | int | 0-based row of the top-left cell. 0–3. |
| `col` | yes | int | 0-based column of the top-left cell. 0–7. |
| `rowSpan` | no | int | Assertion only — see below. |
| `colSpan` | no | int | Assertion only — see below. |
| `label` | no | string | Up to **5 characters**, painted over the middle of the tile. Cosmetic. |
| `color` | no | string | Tile background, `#RRGGBB` or `#AARRGGBB`. Cosmetic. |

**Keys on a `thumbstick`, and only on a thumbstick:**

| Key | Required | Type | Rules |
|---|---|---|---|
| `xMin` | no | int | Value at the left. Default −256. |
| `xMax` | no | int | Value at the right. Default 256. |
| `yMin` | no | int | Value at the bottom. Default −256. |
| `yMax` | no | int | Value at the top. Default 256. |

Each pair must satisfy `min < max`, both within −32768..32767. The two axes are independent.

**Keys on a `slider`, and only on a slider:**

| Key | Required | Type | Rules |
|---|---|---|---|
| `orientation` | yes | string | `"HORIZONTAL"` or `"VERTICAL"`, upper case exactly. |
| `size` | yes | int | Length in cells along the travel axis. Minimum 2; maximum 8 horizontal, 4 vertical. |
| `min` | no | int | Value at the bottom (vertical) or left (horizontal) end. Default −100. |
| `max` | no | int | Value at the top (vertical) or right (horizontal) end. Default 100. |

The other four placeable types take no extra keys at all.

### Spans are derived, not dictated

The app computes every footprint itself, from the type and its parameters: a thumbstick is
always 2×2, a slider's spans come from `size` and `orientation`, and everything else is 1×1. The
server cannot override this — a 3×3 thumbstick is not something the app can render.

`rowSpan` and `colSpan` are therefore **optional assertions**. If sent, the app compares them
against what it derived and rejects the layout if they differ. This is a deliberate redundancy:
it turns a silent disagreement between the builder's idea of a footprint and the app's into one
loud, located error. Send them if the builder tracks them; omit them if it does not.

### `min` and `max` must be whole numbers

Slider bounds must be **integers**, with `min < max`, both within **−32768..32767**.

Values go on the wire as raw 16-bit signed integers with no scaling factor, so a slider's range
is quantized to integer steps: a slider ranged 0..1 has exactly two positions, and a fractional
range is not representable at all. A scaling mechanism is declared in the frame descriptor but
is deliberately inert on both sides and must stay at 1 — a schema declaring anything else is
rejected. Do not attempt to route around this with fractional bounds; give the slider a wider
integer range and scale it on the server after decoding.

### Unknown keys, unknown types

- **An unrecognized key on a control object is ignored, not rejected.** That is what allows a
  future version to add optional parameters without breaking an older app.
- **An unrecognized `type` is rejected.** The app cannot render something it has no
  implementation for, and silently dropping the control would leave a hole in a dashboard the
  server believes it fully specified.

### Appearance: `label` and `color`

Both are **cosmetic and apply to every placeable type**. They change what the app draws and
nothing about what a control emits — not the frame, not the schema, not any value. Omitting
them leaves the app's own defaults.

`label` is at most **5 characters**, which is what a tile can fit. The app truncates rather
than rejecting, so a stricter server can never lock an older app out over a decorative field;
the server validates the length when authoring, which is where the rule belongs.

`color` is a string, not a number, because the app stores a packed ARGB `Int` and a value
such as `0xFF6E1F1F` is 4,285,079,327 unsigned — it does not fit a signed 32-bit JSON
integer and would arrive as something else entirely. Six digits are given full opacity. An
unparseable colour falls back to the default fill rather than failing the layout: a dashboard
is still usable in the wrong colour, and losing the whole thing over one bad swatch would be
a poor trade.

Any colour is accepted, but the app's own palette is deliberately dark and desaturated so the
widget drawn on top — cyan thumb, cyan detents, white readout — stays legible. A bright
choice will fight it.

### Initial values cannot be set in version 1

Every control comes up in its rest position: thumbstick centred at `(0, 0)`, slider at `0`,
switch off, three-way in the middle, button released. There is no key for this. `value` and
`default` are **reserved key names** — do not use them for anything else.

---

## 7. Validation and rejection codes

The builder should enforce all of these locally before ever sending; they are listed here as the
authoritative set so both sides agree on what "valid" means.

`LAYOUT_REJECTED <code> [detail]` — `<code>` is a fixed token for the program, `[detail]` is
free text for a human reading a log and may be absent. Neither contains a newline.

| Code | Cause |
|---|---|
| `BAD_JSON` | Not parseable, or not a JSON object. |
| `BAD_VERSION` | `version` missing, or a version the app does not implement. |
| `GRID_MISMATCH` | `grid` absent, or not exactly 4 rows × 8 columns. |
| `MISSING_FIELD` | A required key is absent, on the envelope or on a control. |
| `UNKNOWN_TYPE` | `type` is not one of the five placeable tags. |
| `TYPE_NOT_PLACEABLE` | `placeholder` appeared in `controls`. |
| `TYPE_CODE_MISMATCH` | `typeCode` was sent and disagrees with `type`. |
| `BAD_ID` | Blank, longer than 32 chars, or containing illegal characters. |
| `DUPLICATE_ID` | Two controls share an `id`. |
| `BAD_NUMERIC_ID` | Not an integer, or outside 0..255. |
| `DUPLICATE_NUMERIC_ID` | Two controls share a `numericId`. |
| `OUT_OF_BOUNDS` | A footprint extends past a grid edge, or `row`/`col` is negative. |
| `OVERLAP` | Two footprints share at least one cell. |
| `SPAN_MISMATCH` | A declared `rowSpan`/`colSpan` disagrees with the derived footprint. |
| `DUPLICATE_SENSOR` | More than one `sensor` control in the layout. |
| `BAD_SLIDER` | Missing or unknown `orientation`; `size` below 2 or past the grid; `min` >= `max`; bounds outside −32768..32767; a non-integer bound. |
| `BAD_RANGE` | A thumbstick axis with `min` >= `max`, bounds outside −32768..32767, or a non-integer bound. |
| `BAD_LABEL` | `label` longer than 5 characters. |
| `BAD_COLOR` | `color` is not `#RRGGBB` or `#AARRGGBB`. |

Example:

```
LAYOUT_REJECTED OVERLAP thumb_1 (0,0 2x2) and gear_switch (1,1) both cover cell (1,1)
```

---

## 8. What the layout determines: the UDP data frame

This section is what makes the layout builder more than a drawing tool. Once a layout is
applied, the entire binary format of the control stream follows from it mechanically — the
server can compute every byte offset before a single frame arrives.

### How fields are derived from the layout

1. Take every control in the layout. (Placeholders never participate — they have no numeric id
   and are never transmitted.)
2. **Sort by `numericId` ascending.**
3. Each control contributes **one field**, except a **thumbstick, which contributes two** (x
   then y) and a **sensor, which contributes three** (yaw, pitch, then roll). This is why the
   frame is described as a flat list of *fields* rather than of controls.
4. Pack them in that order, immediately after a 4-byte header, with **no padding and no tags**.

Field names follow the control's `id`, except the multi-field types: a thumbstick's are
`<id>.x` and `<id>.y`, and a sensor's are `<id>.yaw`, `<id>.pitch` and `<id>.roll`.

### The frame

**Little-endian throughout.**

Header, 4 bytes:

| Offset | Size | Field |
|---|---|---|
| 0 | u8 | `version` — currently 1 |
| 1 | u8 | `fieldCount` |
| 2 | u16 | `sequence`, wrapping at 65536 |

The sequence number exists so the server can detect dropped or reordered datagrams, which UDP
guarantees neither way. It increments once per frame and wraps.

Then the fields, packed with no padding:

| Control | Format | Size | Range |
|---|---|---|---|
| thumbstick x | `i16` | 2 | `xMin`..`xMax`, right positive (default −256..256) |
| thumbstick y | `i16` | 2 | `yMin`..`yMax`, **up positive** (default −256..256) |
| slider | `i16` | 2 | the slider's own `min`..`max` |
| switch | `u8` | 1 | 0..1 |
| button | `u8` | 1 | 0..1 |
| three-way switch | `i8` | 1 | −1..1 |
| sensor yaw / pitch / roll | `i16` ×3 | 6 | −32768..32767, axis position (not degrees) |

Total frame size is `4 + sum of field sizes`. It is fixed for the whole session.

Frames arrive at roughly **60 per second** on a UDP port the server itself allocates during the
negotiation that follows the layout exchange.

### The app confirms it

After the layout is applied, and later in the same handshake, the app sends back a `SCHEMA`
message: a single-line JSON descriptor listing every field with its **explicit byte offset**,
name, numeric id, type code, axis, format and range. The server should treat it as a checkable
restatement of what it already computed from its own layout — the offsets are stated explicitly
precisely so a disagreement surfaces as a bad offset rather than as silently shifted values.

**If the app's `SCHEMA` disagrees with what the builder derived from its own layout, that is a
bug in one of the two implementations.** Do not write runtime code to accommodate it.

---

## 9. Session semantics

### The layout is per-session, and always re-sent

The app **persists nothing** — not the layout, not the server address. More importantly, the app
tears the entire session down when it is backgrounded (the operator switches apps, or a
notification pulls them away) and **renegotiates from the beginning when it returns**, because
the server frees the allocated UDP port on teardown and there is no resuming.

So: **the server must be prepared to send the layout again on every connection**, including the
short-lived ones caused by the operator glancing at something else. Treat it as idempotent; it
is cheap.

### Applying a layout is a full replace

There is no patching, no merging, no partial update. Whatever is on screen is discarded and
replaced by the layout's contents, with placeholders filling everything the layout does not
claim. To change one control, send the whole layout again with that control changed.

### The operator can still edit the dashboard

Applying a server layout does **not** lock the screen. The app has its own on-device editor — a
two-finger tap-and-hold on a tile opens an add/delete dialog — and the operator can change
anything after the layout is applied.

Three consequences the server should be designed around:

- **The server's picture is a guarantee only about the moment the layout was applied.** After a
  local edit it is stale.
- **The stream itself stays coherent.** The frame layout is fixed at negotiation time and keeps
  reporting the controls captured then, so an edit never corrupts or shifts the frames — the
  screen and the stream simply drift apart until the next reconnect.
- **Version 1 does not notify the server of local edits.** A server that must be certain what is
  on screen has to reconnect and re-send. `LAYOUT_CHANGED` is a reserved verb for a future
  version; do not rely on it existing.

Controls the operator adds locally get their numeric id from the app, which picks the lowest
value not already in use — so a local addition cannot collide with a server-assigned id, but it
also will not appear in the stream until the session is renegotiated.

### Local edits are lost on the next reconnect

Combining the two rules above: the operator rearranges some tiles, backgrounds the app, comes
back — the session renegotiates, the server re-sends its layout, and the operator's changes are
gone.

That is intended, not accidental. The server is the author, and a full replace on every session
is what makes the exchange idempotent. But it is surprising the first time it happens to
someone, so if the builder ever offers to push a layout while the app is in use, it is worth
saying so in its UI.

---

## 10. Worked example

A complete layout, the screen it produces, and the frame that results.

### The message

Line-wrapped here for reading only. On the wire it is one line.

```
LAYOUT {"version":1,"name":"Default","grid":{"rows":4,"cols":8},"controls":[
 {"id":"thumb_1","type":"thumbstick","numericId":0,"row":0,"col":0},
 {"id":"throttle_v","type":"slider","numericId":1,"row":0,"col":4,"orientation":"VERTICAL","size":3,"min":-100,"max":100},
 {"id":"pitch_h","type":"slider","numericId":2,"row":3,"col":4,"orientation":"HORIZONTAL","size":3,"min":-100,"max":100},
 {"id":"fire_btn","type":"button","numericId":3,"row":0,"col":2},
 {"id":"gear_switch","type":"switch","numericId":4,"row":1,"col":2},
 {"id":"flap_switch","type":"threeway_switch","numericId":5,"row":2,"col":2}]}
```

### The screen it produces

`.` is a cell the app fills with a placeholder. Names abbreviated to fit.

```
        c0        c1        c2        c3        c4        c5        c6        c7
    +---------+---------+---------+---------+---------+---------+---------+---------+
r0  |      thumb_1      | fire_bt |    .    |         |    .    |    .    |    .    |
    +                   +---------+---------+         +---------+---------+---------+
r1  |                   | gear_sw |    .    | throt_v |    .    |    .    |    .    |
    +---------+---------+---------+---------+         +---------+---------+---------+
r2  |    .    |    .    | flap_sw |    .    |         |    .    |    .    |    .    |
    +---------+---------+---------+---------+---------+---------+---------+---------+
r3  |    .    |    .    |    .    |    .    |           pitch_h           |    .    |
    +---------+---------+---------+---------+---------+---------+---------+---------+
```

13 of the 32 cells are claimed; the app generates 19 placeholders for the rest. Columns 3 and 7
are entirely free.

The app replies:

```
LAYOUT_ACK
```

### The frame that follows

Sorted by numeric id, thumbstick contributing two fields: **7 fields, 15 bytes.**

| Offset | Size | Field | From |
|---|---|---|---|
| 0 | 1 | `version` = 1 | header |
| 1 | 1 | `fieldCount` = 7 | header |
| 2 | 2 | `sequence` | header |
| 4 | 2 | `thumb_1.x` — i16, −256..256 | numericId 0, axis 0 |
| 6 | 2 | `thumb_1.y` — i16, −256..256 | numericId 0, axis 1 |
| 8 | 2 | `throttle_v` — i16, −100..100 | numericId 1 |
| 10 | 2 | `pitch_h` — i16, −100..100 | numericId 2 |
| 12 | 1 | `fire_btn` — u8, 0..1 | numericId 3 |
| 13 | 1 | `gear_switch` — u8, 0..1 | numericId 4 |
| 14 | 1 | `flap_switch` — i8, −1..1 | numericId 5 |

A frame with sequence 258, the stick pushed left and up to (−100, 75), throttle at 0, pitch at
−100, the button held, the switch off and the three-way lever down:

```
01 07 02 01 9C FF 4B 00 00 00 9C FF 01 00 FF
^v ^c ^seq ^x    ^y    ^thr  ^pit  ^b ^s ^3w
```

Everything little-endian: sequence 258 is `02 01`, −100 is `9C FF`, 75 is `4B 00`, and the
signed byte −1 is `FF`.

---

## 11. Checklist for the builder

Before sending, the builder should have verified all of the following. Every one of them
corresponds to a rejection code in §7.

**Envelope**

- [ ] `version` is 1.
- [ ] `grid` is exactly `{"rows":4,"cols":8}`.
- [ ] `controls` is present and is an array (possibly empty).
- [ ] The whole payload is one line, valid UTF-8, with no raw newlines.

**Every control**

- [ ] `type` is one of `thumbstick`, `slider`, `switch`, `threeway_switch`, `button`,
      `sensor` — never `placeholder`.
- [ ] At most one `sensor` in the whole layout.
- [ ] `id` is 1–32 chars of `A–Z a–z 0–9 _ -`, and unique across the layout.
- [ ] `numericId` is an integer 0–255, and unique across the layout.
- [ ] `row` is 0–3 and `col` is 0–7.
- [ ] `row + rowSpan <= 4` and `col + colSpan <= 8` for the footprint the type implies.
- [ ] Its footprint shares no cell with any other control's.
- [ ] If `typeCode` is sent, it matches `type`. If `rowSpan`/`colSpan` are sent, they match the
      derived footprint.

**Every slider**

- [ ] `orientation` is exactly `"HORIZONTAL"` or `"VERTICAL"`.
- [ ] `size` is an integer ≥ 2, ≤ 8 horizontal / ≤ 4 vertical, and fits from its anchor.
- [ ] `min` and `max`, if sent, are integers with `min < max`, both in −32768..32767.

**Every thumbstick**

- [ ] `xMin` < `xMax` and `yMin` < `yMax`, if sent, all within −32768..32767.
- [ ] Remember an asymmetric range does not rest at 0.

**Advisable, not enforced**

- [ ] Nothing critical is placed at `(0, 7)` — the app's "..." menu button overlaps it.
- [ ] Numeric ids are assigned in a readable order, since they determine field order in the
      frame.

---

## 12. What the server does with the values afterwards

Out of scope for this contract, but worth knowing so it is not mistaken for something the
app is involved in: the server can **invert, cap and remap each axis independently** after
decoding, before driving its virtual joystick.

None of it is negotiated. The app is unaware, the `SCHEMA` still declares the real range, and
nothing here changes a single byte on the wire. A cap of ±15 on an axis declared ±30 simply
means the server treats ±15 as full deflection — the phone keeps sending ±30.

Do not add layout keys for any of it. It is a property of a particular PC setup, not of the
dashboard.

---

## 13. Not in version 1

Recorded so the builder does not design around something that will not be there:

- **Initial values cannot be set.** Everything starts at rest.
- **The app never pushes a layout up**, and never notifies the server that the operator edited
  the dashboard.
- **Nothing is persisted on the app side.** Every session starts from whatever the server sends.
- **There is no per-control colour, icon, font or styling of any kind.** The app draws every
  control in its own theme, and the layout has no influence over appearance beyond type, size
  and position.

# Layout Description Protocol: server-defined dashboards

> **Status:** **implemented on both sides.** The catalogue now also contains `sensor`
> (typeCode 6) — see `server_layout_desc.md` §3, which is the authoritative copy of this
> contract and the one to update first.
> This document is the contract for a message that travels **server → app**, the opposite
> direction from everything in `tcp.md` §4. It defines how `server-program` tells
> `sensor-APP` what controls to put on screen and where, so the dashboard can be designed on
> the PC instead of on the phone.

---

## 1. Why this exists, and what it is not

The app can already build a dashboard: it ships a hard-coded default layout and lets the
operator add and delete controls with a two-finger hold. That is fine for one device and
useless for anything else — the layout cannot be authored, saved, shared, or version-matched
to whatever the PC side is mapping the controls onto.

This protocol moves layout authorship to the server. The server sends a **layout
description**; the app validates it, rebuilds its grid from it, and only then negotiates the
data stream. The phone becomes a renderer for a design that lives on the PC.

### Two schemas, two directions — do not confuse them

| | Direction | Answers | Defined in |
|---|---|---|---|
| **Layout schema** (this document) | server → app | *What controls exist, and where do they go on screen?* | here |
| **Data-frame schema** (`SCHEMA {json}`) | app → server | *How do I decode the bytes in a UDP frame?* | `tcp.md` §4 |

They describe the same set of controls from opposite ends. The layout schema comes **first**
and is what the data-frame schema is then derived from — the app builds its `ControlSchema`
out of whatever controls the layout produced. That ordering is the whole point: it means the
server can predict, from the layout it just sent, exactly what the app's `SCHEMA` reply will
say and exactly what every byte of every UDP frame will mean, without guessing.

### What this does not do

- It does not carry control **values**. That is the UDP data frame's job.
- It does not carry **output mappings** — which key, axis or button a control drives on the
  PC. That is entirely server-side; the app never needs to know.
- It does not **persist** anything. The app holds the layout in memory for the session; see
  §8.

---

## 2. Where it sits in the handshake

The layout exchange is inserted between `HELLO_ACK` and `REQUEST_STREAM` in the flow from
`tcp.md` §5.

```
App    → HELLO willzed
Server → HELLO_ACK
Server → LAYOUT {json}          ← this document
App    → LAYOUT_ACK             ← or LAYOUT_REJECTED <code> [detail]
App    → REQUEST_STREAM
Server → PORT <n>
…the rest of tcp.md is unchanged…
```

**It goes before the port request, not after.** Everything downstream depends on which
controls exist: the numeric ids in the data frame, the field count, the frame size, the byte
offsets. Applying the layout first means the app's `SCHEMA` is derived from the server's own
layout by construction, so the two can never disagree. Sending a layout after the data-frame
schema had already been agreed would invalidate it immediately.

### The server must always answer

After sending `HELLO_ACK`, the server **must** send exactly one of:

| Message | Meaning |
|---|---|
| `LAYOUT {json}` | Replace the app's dashboard with this. |
| `NO_LAYOUT` | I have no layout to push; keep whatever you have. |

There is no third option, and silence is not one. The app waits **5000 ms** — the same
handshake timeout as `HELLO_ACK` and `PORT` in `tcp.md` — and if nothing arrives it keeps its
local layout and continues to `REQUEST_STREAM` anyway. That fallback exists so a server that
predates this document still connects; it is not a normal path, and it costs a five-second
stall on every single connect. Send `NO_LAYOUT`.

### No retries here

Unlike `SCHEMA` and `READY?`, which `tcp.md` retries three times, this is a **single round
trip with no retransmission on either side.** Those retries exist to cover a slow or busy
server, not packet loss — CHANNEL 1 is TCP and delivers. The app applies the layout and
answers once; the server should wait for that answer rather than resending.

### Every session, from scratch

`tcp.md` Flow 4: the app tears the whole session down on `onPause` and renegotiates from
`INITIAL_STATE` on `onResume`. There is no resuming, and **the layout is part of what is
renegotiated.** The server must be prepared to send the same layout again on every
connection, including the ones caused by the operator glancing at a notification. It is
cheap; treat it as idempotent.

---

## 3. Wire format

One line of UTF-8 on CHANNEL 1, exactly like every other control-plane message: the verb
`LAYOUT`, one space, then the JSON object.

**The JSON must be a single line.** No raw newlines anywhere inside it, including inside
string values — the app reads the control plane with `BufferedReader.readLine()`, so an
embedded newline does not produce a parse error, it produces two truncated messages and a
desynchronized channel. Escape as `\n` if a value ever needs one.

There is no hard length limit. A full 32-control layout runs to a few kilobytes, which is
fine; keeping the whole message under 16 KB is a sane self-imposed ceiling.

### The envelope

```json
{"version":1,"name":"Cockpit A","grid":{"rows":4,"cols":8},"controls":[ … ]}
```

| Key | Required | Type | Meaning |
|---|---|---|---|
| `version` | yes | int | Layout format version. Currently **1**. Bumped only if the shape below changes incompatibly. |
| `name` | no | string | Human-readable label for the layout. The app may show it; it has no protocol meaning. |
| `grid` | yes | object | `{"rows":R,"cols":C}` — the grid the layout was authored against. |
| `controls` | yes | array | The controls to place. May be empty (see below). |

`grid` is **an assertion, not an instruction.** The app's grid is a compile-time constant
(`GridSpec.ROWS` = 4, `GridSpec.COLS` = 8) and it cannot resize itself, so a layout claiming
any other dimensions is rejected outright with `GRID_MISMATCH` rather than being squeezed to
fit. It is required precisely so that mismatch surfaces as one clear error instead of a
scatter of `OUT_OF_BOUNDS` failures on individual controls.

`"controls":[]` is legal and means **an entirely empty dashboard** — every cell becomes a
placeholder. It is the way to clear the screen, not a malformed payload.

The order of the `controls` array does not matter. Placement is absolute, and the data frame
is ordered by `numericId` (§7), so nothing downstream depends on array position.

---

## 4. The control object

```json
{"id":"throttle_v","type":"slider","numericId":1,"row":0,"col":4,
 "orientation":"VERTICAL","size":3,"min":-100,"max":100}
```

### Common keys — every control

| Key | Required | Type | Rules |
|---|---|---|---|
| `id` | yes | string | Stable human-readable identifier. Unique within the layout. 1–32 chars, `[A-Za-z0-9_-]`. |
| `type` | yes | string | Type tag from the table in §5. Authoritative. |
| `typeCode` | no | int | uint8 code from §5. If present it **must** agree with `type`. |
| `numericId` | yes | int | 0–255, unique within the layout. Server-assigned — see §7. |
| `row` | yes | int | 0-based row of the control's **top-left** cell. |
| `col` | yes | int | 0-based column of the control's **top-left** cell. |
| `rowSpan` | no | int | Assertion only — see below. |
| `colSpan` | no | int | Assertion only — see below. |
| `label` | no | string | **Reserved.** Parsed, validated as a string, and currently ignored. |

**`id` uniqueness is load-bearing, not cosmetic.** The app renders each tile inside
`key(control.id)`, which is what stops Compose reusing one control's gesture handler for
another (see `technical_data.md` §4 — this caused a real bug where dragging one slider moved
a different one). Two controls sharing an id would resurrect exactly that class of fault, so
duplicates are rejected rather than de-duplicated.

**`label` is accepted now and ignored now.** Control labels are on the app's backlog
(`technical_data.md` §10) and tiles currently show only a numeric readout. Sending a label
today is harmless and will start rendering when the feature lands; it must never cause a
rejection. Do not put anything load-bearing in it.

### Spans are derived, not dictated

The app computes every footprint from the type and its parameters. A thumbstick is always
2×2; a slider's spans come from its `size` and `orientation`; everything else is 1×1. The
server does not get to override this — a 3×3 thumbstick is not a thing the app can render.

`rowSpan` and `colSpan` are therefore **optional assertions**. If present, the app checks
them against what it derived and rejects the layout with `SPAN_MISMATCH` if they differ. This
mirrors why `tcp.md` §4 states byte offsets explicitly instead of letting the server
accumulate them: a redundant, checkable statement turns a silent disagreement into one loud
error at the point of disagreement. Send them if your authoring tool knows them; omit them if
it does not.

### Footprint rules

- The whole footprint must fit inside the grid: `row + rowSpan <= 4` and `col + colSpan <= 8`.
- **No two controls may overlap.** Not a single cell.
- Cells no control claims are filled automatically by the app with placeholders. Do not
  describe them (§5).

---

## 5. Control types

Mirrors `ControlType` in the app. **The codes are a frozen external contract** — the same
numbers appear in the data frame's `typeCode`. They are never renumbered, and a removed
type's code is never recycled.

| `type` | `typeCode` | Footprint | Extra keys | Frame format |
|---|---|---|---|---|
| `thumbstick` | 1 | always 2×2 | none | two `i16`, −100..100 |
| `slider` | 2 | `size` along its axis, 1 across | `orientation`, `size`, `min`, `max` | one `i16`, `min`..`max` |
| `switch` | 3 | 1×1 | none | one `u8`, 0..1 |
| `threeway_switch` | 4 | 1×1 | none | one `i8`, −1..1 |
| `button` | 5 | 1×1 | none | one `u8`, 0..1 |
| `placeholder` | 0 | 1×1 | — | **never transmitted** |

### `placeholder` must not appear in a layout

Placeholders are generated by the app to fill every cell no real control covers, maintaining
its internal rule that every cell of the grid is covered by exactly one control. They are
empty cells, not widgets: they hold no value, get no `numericId`, and are never streamed.
A layout containing one is rejected with `TYPE_NOT_PLACEABLE`. Leave the cell out and the app
will fill it.

### Slider parameters

| Key | Required | Type | Rules |
|---|---|---|---|
| `orientation` | yes | string | `"HORIZONTAL"` or `"VERTICAL"`, upper case. |
| `size` | yes | int | Length in cells along the travel axis. **Minimum 2** — a 1-cell slider has no usable travel. Max 8 horizontal, 4 vertical. |
| `min` | no | int | Value at the bottom (vertical) or left (horizontal) end. Default −100. |
| `max` | no | int | Value at the top (vertical) or right (horizontal) end. Default 100. |

`VERTICAL` means `rowSpan = size, colSpan = 1`; `HORIZONTAL` means `rowSpan = 1, colSpan =
size`.

**`min` and `max` must be whole numbers, `min < max`, both within −32768..32767.** They are
sent on the wire as a raw `i16` with `scale` fixed at 1, so a range is quantized to integer
steps and a range narrower than a few units is mostly useless — a slider ranged 0..1 has two
positions. The `scale` mechanism that would fix this is deliberately inert on both sides:
see the note on `ControlField.scale` in `net/control/ControlSchema.kt`, which spells out that
the app never applies it and the Python server rejects any schema declaring anything but 1.
Do not try to route around it by sending fractional bounds.

### Everything else

The single-cell types take no parameters, and neither does the thumbstick. Any unrecognized
key on a control object is **ignored, not rejected** — that is what lets a future version add
optional parameters without breaking an older app. Unrecognized *types*, by contrast, are
rejected: the app cannot render something it has no composable for, and silently dropping the
control would leave a hole in a dashboard the server believes it fully specified.

### Initial values are not settable in version 1

Every control comes up in its rest position: thumbstick centred, slider at 0, switches off,
three-way neutral, button released. There is no key for this and the app's models take no
such constructor argument. `value` and `default` are **reserved key names** — do not use them
for anything else.

---

## 6. The app's answer

Exactly one line, always sent.

| Message | Meaning |
|---|---|
| `LAYOUT_ACK` | Validated and applied. The dashboard now matches what you sent. |
| `LAYOUT_REJECTED <code> [detail]` | Nothing was applied. The previous layout is still on screen. |

**Application is atomic.** The app validates the entire payload before touching the grid, so
a rejected layout leaves the dashboard exactly as it was — there is no partial application
and no half-built screen. The operator keeps whatever was there before.

**Rejection is not fatal.** The app continues to `REQUEST_STREAM` with its existing layout,
and the data-frame schema it eventually sends will describe *that* layout, not the one you
tried to push. If the server cannot work with a dashboard it did not design, it should send
`STOP` on receiving `LAYOUT_REJECTED` and give up cleanly, rather than streaming against a
layout it does not know.

### Rejection codes

`<code>` is a fixed token for the program; `[detail]` is free text for a human reading a log,
and may be absent. Neither may contain a newline.

| Code | Cause |
|---|---|
| `BAD_JSON` | Not parseable, or not a JSON object. |
| `BAD_VERSION` | `version` missing, or a version this app does not implement. |
| `GRID_MISMATCH` | `grid` absent, or not 4 rows × 8 columns. |
| `MISSING_FIELD` | A required key is absent on the envelope or on a control. |
| `UNKNOWN_TYPE` | `type` is not one of the tags in §5. |
| `TYPE_NOT_PLACEABLE` | `placeholder` appeared in `controls`. |
| `TYPE_CODE_MISMATCH` | `typeCode` was sent and disagrees with `type`. |
| `BAD_ID` | Blank, over 32 chars, or illegal characters. |
| `DUPLICATE_ID` | Two controls share an `id`. |
| `BAD_NUMERIC_ID` | Outside 0..255, or not an integer. |
| `DUPLICATE_NUMERIC_ID` | Two controls share a `numericId`. |
| `OUT_OF_BOUNDS` | A footprint extends past the grid edge, or `row`/`col` is negative. |
| `OVERLAP` | Two footprints share at least one cell. |
| `SPAN_MISMATCH` | A declared `rowSpan`/`colSpan` disagrees with the derived footprint. |
| `BAD_SLIDER` | Missing or unknown `orientation`, `size` < 2 or past the grid, `min` >= `max`, or bounds outside i16. |

Example:

```
LAYOUT_REJECTED OVERLAP thumb_1 (0,0 2x2) and gear_switch (1,1) both cover cell (1,1)
```

---

## 7. Numeric ids, and how the data frame follows from the layout

**The server assigns `numericId`.** The app honours the numbers verbatim — it does not
renumber, compact, or reorder them — and echoes them back in the `SCHEMA` message defined in
`tcp.md` §4. So the server knows what every field in every UDP frame refers to before a single
frame arrives, rather than having to learn its own controls' numbering back from the client.

Two consequences worth stating outright:

- **The ids need not be contiguous or sorted.** `{0, 7, 200}` is a perfectly good set. Only
  uniqueness and the 0..255 range are enforced.
- **They are session-scoped, not identity.** The stable identity of a control is its string
  `id`; the numeric id is a compact stand-in for one session's frames. If the operator edits
  the dashboard (§8), a number can end up meaning a different control than it did.

### Deriving the frame

Given a layout, the data frame that follows is fully determined by `tcp.md` §4:

1. Take every control (placeholders excluded — they have no `numericId` and are never sent).
2. Sort by `numericId`, then by axis.
3. Each control contributes one field, **except a thumbstick, which contributes two** — `x`
   then `y`, named `<id>.x` and `<id>.y`.
4. Pack after the 4-byte header with no padding, little-endian, using the format from the
   §5 table.

The server can compute the resulting `frameBytes` and every field offset from its own layout
before the app replies. The app's `SCHEMA` message will then state those same offsets
explicitly — treat any disagreement as a bug in one of the two implementations, not something
to accommodate at runtime.

---

## 8. Lifetime of an applied layout

### The operator can still edit it

Applying a server layout does **not** lock the dashboard. The two-finger hold still opens the
add and delete dialogs, and the operator can change anything.

That has a consequence the server must plan for: **the layout the server sent is only a
guarantee about the moment it was applied.** After a local edit the server's picture is stale.
The data stream itself stays coherent — the data-frame schema is a snapshot taken at
negotiation time and keeps reporting the controls it captured (`tcp.md` §6), so an edit does
not corrupt the frames, it just means the dashboard and the stream have drifted apart until
the next reconnect.

Controls the operator adds get their `numericId` from the app, which allocates the lowest
value not already in use — so a locally added control cannot collide with a server-assigned
id, but it also will not appear in the stream until the session is renegotiated.

**Version 1 does not notify the server of local edits.** `LAYOUT_CHANGED` is a reserved verb
for a future version; until it exists, a server that needs to be certain what is on screen
must reconnect and resend.

### It does not survive backgrounding

The app persists nothing — not the layout, not the server address (`technical_data.md` §10).
Combined with the renegotiate-on-resume rule from §2, that means: the operator backgrounds
the app, comes back, and the session renegotiates, at which point **the server's layout is
re-sent and replaces everything, including any local edits made before backgrounding.**

That is the intended behaviour, not an accident — the server is the author, and a full replace
on every session is what makes the exchange idempotent — but it is surprising the first time
it happens to a user who spent a minute rearranging tiles. Worth surfacing in the server's UI
if it ever offers to push a layout mid-use.

---

## 9. Worked example

The app's built-in default layout, expressed as a `LAYOUT` payload. Line-wrapped here for
reading only — on the wire it is one line.

```
LAYOUT {"version":1,"name":"Default","grid":{"rows":4,"cols":8},"controls":[
 {"id":"thumb_1","type":"thumbstick","numericId":0,"row":0,"col":0},
 {"id":"throttle_v","type":"slider","numericId":1,"row":0,"col":4,"orientation":"VERTICAL","size":3,"min":-100,"max":100},
 {"id":"pitch_h","type":"slider","numericId":2,"row":3,"col":4,"orientation":"HORIZONTAL","size":3,"min":-100,"max":100},
 {"id":"fire_btn","type":"button","numericId":3,"row":0,"col":2},
 {"id":"gear_switch","type":"switch","numericId":4,"row":1,"col":2},
 {"id":"flap_switch","type":"threeway_switch","numericId":5,"row":2,"col":2}]}
```

Which occupies the grid like this — `.` is a cell the app fills with a placeholder, and
names are abbreviated to fit:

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

13 of the 32 cells are claimed; the app generates 19 placeholders for the rest.

The app replies:

```
LAYOUT_ACK
```

and later, from that same layout, sends the data-frame schema — this is the identical example
worked in `tcp.md` §4, which is the point:

```
SCHEMA {"version":1,"byteOrder":"little","frameBytes":15,"headerBytes":4,"fieldCount":7,
 "fields":[
  {"offset":4,"name":"thumb_1.x","numericId":0,"typeCode":1,"axis":0,"format":"i16","scale":1,"min":-100,"max":100},
  {"offset":6,"name":"thumb_1.y","numericId":0,"typeCode":1,"axis":1,"format":"i16","scale":1,"min":-100,"max":100},
  {"offset":8,"name":"throttle_v","numericId":1,"typeCode":2,"axis":0,"format":"i16","scale":1,"min":-100,"max":100},
  {"offset":10,"name":"pitch_h","numericId":2,"typeCode":2,"axis":0,"format":"i16","scale":1,"min":-100,"max":100},
  {"offset":12,"name":"fire_btn","numericId":3,"typeCode":5,"axis":0,"format":"u8","scale":1,"min":0,"max":1},
  {"offset":13,"name":"gear_switch","numericId":4,"typeCode":3,"axis":0,"format":"u8","scale":1,"min":0,"max":1},
  {"offset":14,"name":"flap_switch","numericId":5,"typeCode":4,"axis":0,"format":"i8","scale":1,"min":-1,"max":1}
 ]}
```

Seven fields, fifteen bytes, and every offset predictable from the layout above.

---

## 10. What the app still has to build

None of this exists in the client yet. For whoever implements it, the seams are already
there:

| Piece | Where it goes |
|---|---|
| Parse and validate the payload into a list of controls | new file in `net/control/`, alongside `ControlSchema.kt` |
| Rebuild the grid atomically, preserving the covering invariant | a new `applyLayout(...)` on `layout/UIManager.kt`, next to `initializeEmptyGrid()` |
| The `LAYOUT` / `NO_LAYOUT` / `LAYOUT_ACK` / `LAYOUT_REJECTED` vocabulary | `net/tcp/ProtocolMessages.kt` |
| A step between `SAY_HELLO` and `WAITING_PORT_OFFER` | `net/tcp/NegotiationState.kt` and `StreamNegotiator.kt` |

Two things to be careful about, both already learned the hard way elsewhere in this codebase:

- **Rebuilding the grid must go through the covering invariant**, not around it: every cell
  covered by exactly one control, real controls covering their whole span, a 1×1 placeholder
  in every unclaimed cell. `UIManager` documents why, and `isCellFree`, `canPlace` and the
  add/delete dialogs all depend on it holding.
- **Validation must run to completion before the control list is touched.** `controls` is a
  `mutableStateListOf`, so a partially applied layout is not an abstract concern — it renders,
  immediately, in whatever half-built state it was abandoned in.

---

## 11. Open questions

Recorded rather than guessed at:

- **Should the app be able to push a layout *up*?** The operator can edit the dashboard, and
  those edits currently die at the next reconnect. A `LAYOUT_CHANGED` notification, or a full
  upload so the server can save what the operator built, is the obvious next step and is
  deliberately not specified here.
- **Layout persistence on the app side.** Nothing is stored today. If the app ever caches the
  last applied layout, this document needs a rule for which wins on reconnect.
- **Multiple layouts / profiles.** The app's menu has a disabled "Profile management" entry
  with no design behind it. If profiles arrive, `name` is the seam — a layout would need an
  identifier stable across sessions, which `name` currently is not.

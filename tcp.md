# Stream Negotiation Protocol: State Machine Definitions

> **Status:** implemented on the app (client) side. The server side is not written yet.
> This document is the contract between the two — every message name and byte offset below
> is mirrored in `net/tcp/ProtocolMessages.kt` and `net/control/ControlSchema.kt`.

## Network Definitions

* **CHANNEL 1**: Reliable TCP between `sensor-APP` and `server-program`, on **`server_port`**.
  The Control Plane: negotiates and manages state. Stays open for the whole session — it
  carries `STOP` and its closure is how a dropped session is detected.
* **CHANNEL 2**: Unreliable UDP for the actual control-data stream. **The port is allocated by
  the server** and sent over CHANNEL 1. It is never derived or guessed by the app.

### Not part of this protocol

The **OpenTrack rotation stream** is a separate mechanism with its own connect action, on
**`server_port + 1`**, using the 48-byte OpenTrack frame. It does not negotiate, and it runs
independently of everything below. It is mentioned here only because the app will **reject a
port offer equal to `server_port + 1`** — two different frame formats on one port would
interleave.

---

## 1. Wire Format (CHANNEL 1)

**Newline-delimited UTF-8, one message per line, space-separated tokens.** Chosen over binary
framing because the control plane is low-rate and rarely used, and driving either end from
`netcat` while debugging is worth more than compactness here.

| Direction | Message | Meaning |
|---|---|---|
| App → Server | `HELLO willzed` | Identification on connect |
| Server → App | `HELLO_ACK` | Client accepted |
| Server → App | `LAYOUT {json}` | Dashboard to render — see `layout_description.md` |
| Server → App | `NO_LAYOUT` | Nothing to push; keep the current dashboard |
| App → Server | `LAYOUT_ACK` | Validated and applied |
| App → Server | `LAYOUT_REJECTED <code> [detail]` | Nothing applied; previous dashboard kept |
| App → Server | `REQUEST_STREAM` | Asking for a UDP port |
| Server → App | `PORT <n>` | **The port the server actually allocated.** Any valid port; not a fixed value |
| App → Server (**UDP**) | `TEST willzed` | Reachability probe on the allocated port |
| Server → App | `PORT_CONFIRMED` | Test payload received |
| Server → App | `PORT_FAILED [reason]` | Timed out or refused |
| App → Server | `SCHEMA {json}` | Single-line JSON describing the data frame — see §4 |
| Server → App | `SCHEMA_ACK` | Layout understood |
| App → Server | `READY?` | Synchronization check |
| Server → App | `READY` | Server is processing UDP data |
| App → Server | `STOP` | Tear down; free the port |

The identity token `willzed` appears in exactly two places: the TCP `HELLO` and the UDP
`TEST` payload.

### Timing

| Parameter | Value |
|---|---|
| TCP connect timeout | 5000 ms |
| `HELLO_ACK` / `PORT` timeout | 5000 ms |
| `LAYOUT` / `NO_LAYOUT` wait after `HELLO_ACK` | 5000 ms, then keep the current dashboard |
| Reconnect delay after the server drops us | 900 ms, max 5 consecutive attempts |
| Retry interval (test, schema, ready) | 500 ms |
| `TEST` attempts | **4 total** |
| `SCHEMA` attempts | 3 total |
| `READY?` attempts | 3 total |
| Control frame interval | 16 ms (~60 Hz) |

---

## 2. sensor-APP (Client) State Machine

* **`INITIAL_STATE`**: Application started, no TCP connection. The baseline, and where every
  failure path ends up.
* **`SAY_HELLO`**: TCP (CHANNEL 1) connected. App sends the initial handshake message.
* **`APPLYING_LAYOUT`**: App received `HELLO_ACK` and is waiting for `LAYOUT` or
  `NO_LAYOUT`. A valid layout is applied atomically and answered with `LAYOUT_ACK`; an
  invalid one is answered `LAYOUT_REJECTED <code>` and leaves the dashboard untouched.
  Silence for 5s means an older server, and the app carries on with its own dashboard.

* **`WAITING_PORT_OFFER`**: App received `HELLO_ACK`, sent `REQUEST_STREAM`, and is waiting
  for the allocated UDP port number.
* **`PORT_TESTING`**: App received the target UDP port. It sends the `TEST_PAYLOAD` over UDP
  (CHANNEL 2) every 500ms until it receives a response or hits the 4-attempt limit.
  Confirmation arrives over **TCP**, not UDP — the server has no return address for the app's
  ephemeral source port and does not need one.
* **`SENDING_SCHEMA`**: Port confirmed. App sends the `SCHEMA` descriptor and waits for
  `SCHEMA_ACK`, retrying every 500ms up to 3 times.
  * *Rationale:* the data frame is a packed binary blob with no per-field tags — that is what
    keeps it small — so the server can only decode it if it is told the field order and sizes
    first. This step sits after the port is proven and before the readiness query, so that
    "are you ready?" means "ready to receive the layout I just described".
* **`STREAM_READY`**: Schema acknowledged. App asks via TCP: *"Are you in the stream ready
  state?"* (`READY?`).
  * *Timeout Rule:* waits 500ms for a reply. If none, asks again — 3 total attempts. If all
    time out, it transitions to `STREAM_STOPPING` and resets to `INITIAL_STATE`.
* **`STREAMING`**: App received `READY`. It begins streaming control frames over UDP at ~60Hz.
* **`PORT_FAILED`**: App hit its retry limit for the UDP `TEST_PAYLOAD`, or the server sent
  `PORT_FAILED`. The app notifies the user, **sends `STOP` so the server frees the port
  immediately** rather than waiting out its own timeout, and drops back to `INITIAL_STATE`.
* **`STREAM_STOPPING`**: The user stops the stream, or a fatal sync timeout occurred. The app
  sends `STOP` via TCP, closes its sockets, and returns strictly to `INITIAL_STATE`.
* **`ORPHANED`**: Emergency state. If the TCP connection drops unexpectedly at any point, the
  app transitions here, stops sending UDP data, cleans up, and returns to `INITIAL_STATE`.

---

## 3. server-program (Server) State Machine

* **`S_INITIAL_STATE`**: Listening for new TCP connections. No active sessions.
* **`S_HELLO_RECEIVED`**: Received the handshake, validates the client (the payload must
  contain `willzed`), and sends back `HELLO_ACK`.
* **`S_ALLOCATING_PORT`**: Dynamically finds an available UDP port on its OS, binds a socket
  to it, and sends **that** port number back via TCP as `PORT <n>`.
* **`S_WAITING_TEST_PAYLOAD`**: Listening on the newly opened UDP port with a generous timeout
  (5–10 seconds) to cover the app's retries.
* **`S_PORT_TIMEOUT`**: No `TEST_PAYLOAD` within the window. Sends `PORT_FAILED` via TCP,
  closes the UDP socket, and transitions to `S_TEARDOWN`.
* **`S_SCHEMA_RECEIVED`**: Received the `SCHEMA` line. Parses the field layout, retains it for
  the session, and replies `SCHEMA_ACK`. A schema it cannot parse should be answered with
  `PORT_FAILED` and torn down rather than silently accepted.
* **`S_STREAM_READY`**: Received the `TEST_PAYLOAD` via UDP; sent `PORT_CONFIRMED` and is
  waiting for the app's schema and status query.
* **`S_STREAMING`**: On receiving `READY?`, replies `READY` and transitions here to decode
  incoming UDP frames using the retained schema.
* **`S_TEARDOWN`**: Triggered by a `STOP` command, a TCP timeout, or an error. Closes the UDP
  socket, releases the port, severs CHANNEL 1, and returns to `S_INITIAL_STATE`.

---

## 4. The Data Frame (CHANNEL 2)

Little-endian throughout, matching the OpenTrack frame so the whole app speaks one byte order.

### Header — 4 bytes

| Offset | Size | Field |
|---|---|---|
| 0 | u8 | `version` (currently 1) |
| 1 | u8 | `fieldCount` |
| 2 | u16 | `sequence`, wrapping — lets the server spot dropped or reordered datagrams, which UDP guarantees neither way |

### Fields

Packed immediately after the header, in schema order, with **no padding and no tags**. Each
control contributes one field, except a **thumbstick, which contributes two** (`x` then `y`) —
which is why the schema is a flat list of *fields*, not of controls.

| Control | Format | Range |
|---|---|---|
| Thumbstick x, y | `i16` each | −100..100, **up and right positive** |
| Slider | `i16` | the slider's own `min`..`max`, reported in the schema |
| On/Off switch | `u8` | 0..1 |
| Push button | `u8` | 0..1 |
| 3-way switch | `i8` | −1..1 |

Field order is **by the owning control's numeric id, then by axis** — deterministic and
reproducible, not dependent on list insertion order.

### The SCHEMA descriptor

Single-line JSON. Byte offsets are stated explicitly rather than left for the server to
accumulate: it makes the contract checkable, and a mismatch surfaces as a bad offset instead
of silently shifted values.

```json
{"version":1,"byteOrder":"little","frameBytes":15,"headerBytes":4,"fieldCount":7,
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

`scale` divides the raw integer to recover the real value. It is `1` everywhere today; it
exists so a finer-grained control can be added later without a new frame version.

`typeCode` values: 0 placeholder, 1 thumbstick, 2 slider, 3 switch, 4 three-way, 5 button.
These are fixed — do not renumber, and do not recycle a removed type's code.

**Worked example.** The default layout produces a 15-byte frame. With sequence 258, thumb at
(−100, 75), throttle 0, pitch −100, button pressed, switch off, 3-way south:

```
01 07 02 01 9C FF 4B 00 00 00 9C FF 01 00 FF
^v ^c ^seq ^x    ^y    ^thr  ^pit  ^b ^s ^3w
```

---

## 5. Machine Flow Validations

### Flow 1: The Happy Path
1. **Handshake:** App connects TCP (`SAY_HELLO`) → Server accepts and ACKs (`S_HELLO_RECEIVED`).
2. **Allocation:** App waits (`WAITING_PORT_OFFER`) → Server opens an available port and sends
   it via TCP (`S_ALLOCATING_PORT`).
3. **Testing:** Server listens on UDP (`S_WAITING_TEST_PAYLOAD`) → App fires UDP test packets
   (`PORT_TESTING`).
4. **Confirmation:** Server catches a UDP packet, sends TCP `PORT_CONFIRMED`, and waits
   (`S_STREAM_READY`) → App receives confirmation and stops testing.
5. **Schema:** App sends `SCHEMA` (`SENDING_SCHEMA`) → Server parses and retains the layout,
   replies `SCHEMA_ACK` (`S_SCHEMA_RECEIVED`).
6. **Synchronization Check:** App queries `READY?` (`STREAM_READY`) → Server replies `READY`
   and switches to data processing (`S_STREAMING`).
7. **Streaming:** App receives the reply and streams frames over UDP (`STREAMING`).

### Flow 2: Synchronization Timeout
*(Assuming steps 1–5 succeeded)*
1. App asks `READY?` via TCP.
2. *(Network delay or server lag causes a packet drop.)*
3. 500ms passes. App sends query 2.
4. *(Still no response.)*
5. 500ms passes. App sends query 3 (final retry).
6. *(Still no response.)*
7. **Fatal:** App abandons the attempt, transitions to `STREAM_STOPPING` to warn the server,
   drops the TCP connection, and resets to `INITIAL_STATE`.

The schema step follows the same pattern: 3 attempts at 500ms, then abandon.

### Flow 3: Graceful Teardown
*(Assuming the system is in `STREAMING`)*
1. **User Action:** User selects "Disconnect from server".
2. **Notification:** App transitions to `STREAM_STOPPING` and sends `STOP` via TCP.
3. **App Cleanup:** App closes its UDP stream, closes the TCP connection, goes to `INITIAL_STATE`.
4. **Server Cleanup:** Server receives `STOP`, transitions to `S_TEARDOWN`.
5. **Server Reset:** Server closes the UDP socket, frees the port, closes its side of CHANNEL 1,
   and returns to `S_INITIAL_STATE` to await a completely new connection from any client.

### Flow 4: Backgrounding
The app tears the session down on `onPause` exactly as in Flow 3, and **renegotiates from
`INITIAL_STATE` on `onResume`**. There is no resuming: the server frees the UDP port on
teardown, so the only way back is the full handshake. Holding a TCP socket open while
backgrounded is not something Android honours reliably, and a half-dead connection is worse
than none — the server would sit on an allocated port waiting for data that never arrives.

---

## 6. Known Limitations

* **The schema is a snapshot.** It is built once, at negotiation time, from the controls that
  exist then, and it holds references to those exact objects. Controls added afterwards are
  not streamed; controls deleted afterwards keep reporting their last value. The frame layout
  the server was told about must not change underneath it, so **editing the dashboard requires
  a reconnect to take effect.** Live re-negotiation on layout change is not implemented.
* **A slider whose range is much narrower than 1 unit quantizes**, because values are sent as
  rounded integers. The `scale` field exists to fix this without a frame version bump, but no
  control currently sets it to anything but 1.
* **Nothing authenticates.** `willzed` identifies, it does not authorize.

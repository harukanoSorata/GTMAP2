# GTMap Screencast Protocol v1 (UDP)

This document defines the first version of the LAN screencast protocol
from Android (sender) to the display dashboard (receiver). It is optimized for a
480x320 display, low latency, and simple decoding. It supports delta
updates with tile-based compression.

## Goals
- UDP transport over LAN, no connection setup required.
- Simple decoder on the display dashboard.
- 8-bit pixels, low bandwidth, 10-15 fps initial target.
- Delta updates with tile granularity.
- Extensible for future higher FPS and RGB/8080 displays.

## Non-goals
- Reliability or packet retransmission.
- Perfect visual quality.
- General-purpose streaming for arbitrary resolution.

## Roles
- Sender: Android app (renders map, scales, compresses, sends).
- Receiver: display dashboard (receives, decodes, paints to display).

## Transport
- UDP unicast on LAN.
- Default ports:
  - Data: 37020
  - Control (optional): 37021
- Recommended max UDP payload: 1200 bytes to avoid IP fragmentation.

## Pixel Format (v1)
- PIXEL_RGB332 (8-bit):
  - R: 3 bits, G: 3 bits, B: 2 bits
  - Bits: [RRR GGG BB]
- Receiver expands to RGB565 using a 256-entry LUT.

## Frame Model
- Frame types:
  - KEY: full refresh (all tiles sent)
  - DELTA: only changed tiles sent
- Tile size: 16x16 pixels
- For 480x320: 30x20 tiles (600 tiles total)

## Compression Strategy (v1)
Pipeline on Android:
1) Render map -> scale to 480x320
2) Quantize to RGB332
3) Split into 16x16 tiles
4) Compare with previous frame tiles
5) For changed tiles:
   - Use RLE8 if it is smaller than RAW8
   - Otherwise use RAW8
6) Packetize and send over UDP

### RLE8 format
- Encodes runs as (count, value) pairs
- count: 1..255
- value: 8-bit pixel value
- Data length is provided in the tile header

### RAW8 format
- 256 bytes per 16x16 tile

## Packetization
All fields are little-endian.

### Tile record boundary rule (v1)
- Each UDP packet payload must contain only whole TileRecord items.
- A TileRecord must not be split across packets.
- This keeps the display dashboard receiver simple (no cross-packet reassembly).

### PacketHeaderV1 (18 bytes)
```
struct PacketHeaderV1 {
  char   magic[4];     // "GTSP"
  uint8  version;      // 1
  uint8  flags;        // bit0=FIRST, bit1=LAST
  uint16 header_bytes; // total header bytes (PacketHeader + optional FrameHeader)
  uint32 frame_id;     // incrementing
  uint16 packet_id;    // 0..packet_count-1
  uint16 packet_count; // total packets in this frame
  uint16 payload_len;  // bytes of payload in this packet
}
```

### FrameHeaderV1 (included only in FIRST packet)
```
struct FrameHeaderV1 {
  char   magic[4];       // "GTSF"
  uint8  version;        // 1
  uint8  frame_type;     // 0=DELTA, 1=KEY
  uint8  pixel_format;   // 0=RGB332
  uint8  tile_default;   // 0=RAW8, 1=RLE8 (default for tiles)
  uint16 width;          // 480
  uint16 height;         // 320
  uint8  tile_w;         // 16
  uint8  tile_h;         // 16
  uint16 tiles_in_frame; // number of tile records in payload
  uint32 timestamp_ms;   // sender time
}
```

### TileRecord (repeated in payload)
```
struct TileRecord {
  uint8  tile_x;     // 0..29
  uint8  tile_y;     // 0..19
  uint8  codec;      // 0=RAW8, 1=RLE8
  uint8  reserved;   // 0
  uint16 data_len;   // bytes of tile data
  uint8  data[data_len];
}
```

## Reassembly Rules
- Receiver buffers packets by frame_id.
- If any packet is missing after a timeout (e.g., 100-200 ms), drop frame.
- For DELTA frames, apply tiles over the last complete frame.
- For KEY frames, clear the previous frame and apply all tiles.

## Timing and Pacing
- Initial target: 10-15 fps
- Sender should cap send rate and drop frames if it is overloaded.
- If packet_count becomes too large, reduce fps or fall back to KEY frames.

## Optional Control Channel (future)
Control messages can be added on port 37021 for:
- HELLO / CAPS (screen size, formats, max payload)
- START / STOP streaming
- FPS or quality feedback

## Discovery (v1 optional)
- Android broadcasts `GT_DSC_1` to UDP port 37021.
- The display dashboard replies with `GT_DSC_ACK,<data_port>,<name>,<width>,<height>` to the sender.
- Sender uses the packet source IP as the device IP.

## Speed Test (v1 optional)
All messages use UDP port 37021.

Commands:
- `GT_SPD_UP,<duration_ms>,<payload_bytes>`
- `GT_SPD_DOWN,<duration_ms>,<payload_bytes>`
- `GT_SPD_STOP`

Data packets (from sender or display dashboard):
- Prefix `GT_SPD_DATA` followed by raw payload bytes.

Responses:
- `GT_SPD_ACK,<UP|DOWN>,<duration_ms>,<payload_bytes>`
- `GT_SPD_RESULT,<UP|DOWN>,<bytes>,<elapsed_ms>`
- `GT_SPD_BUSY` / `GT_SPD_IDLE`

## Future Extensions
- QOI for full-frame or tile compression
- Palette updates or adaptive palettes
- Delta encoding with block motion vectors
- Adaptive bitrate and quality based on loss/latency
- Support for 8080/RGB displays

## Full Frame v2 (Fragmented, Optional)
This mode sends an entire frame in fragments. It reduces per-packet overhead and
enables receiver-side buffering and retransmission. The v2 payload can be raw
RGB332 or a custom palette-based QOI stream.

### PacketHeaderV2
Same layout as v1 PacketHeader, but `version=2`.
`packet_id` and `packet_count` map to `chunk_index` and `chunk_count`.

### FrameHeaderV2 (included only in FIRST packet)
```
struct FrameHeaderV2 {
  char   magic[4];       // "GTSF"
  uint8  version;        // 2
  uint8  frame_type;     // 2=FULL
  uint8  pixel_format;   // 0=RGB332, 2=INDEXED_PAL
  uint8  codec;          // 0=RAW (v2 baseline), 2=QOI_PAL
  uint16 width;          // 480
  uint16 height;         // 320
  uint32 frame_bytes;    // payload bytes (compressed)
  uint16 chunk_size;     // payload bytes per packet
  uint16 chunk_count;    // total chunks
  uint32 crc32;          // CRC32 of full frame bytes
  uint32 timestamp_ms;   // sender time
}
```

### Payload (v2)
- RAW: RGB332 bytes for this chunk (frame_bytes == width*height).
- QOI_PAL: palette + token stream payload (frame_bytes == compressed bytes).

#### QOI_PAL payload layout
```
struct QoiPalPayload {
  char   magic[4];        // "GQOI"
  uint8  palette_size;    // 16/32/64
  uint8  index_bits;      // 4/5/6
  uint8  flags;           // bit0=dither (reserved for future)
  uint8  reserved;        // 0
  uint16 palette[palette_size]; // RGB565 LE
  uint8  tokens[];        // QOI-like stream
}
```

#### Token stream (QOI_PAL)
- Token is 1 byte, upper 2 bits are type.
- `00LLLLLL` = RUN: repeat previous index (L+1 times, 1..64).
- `01LLLLLL` = LIT: next (L+1) indices, bit-packed with `index_bits`.
- `10xxxxxx` / `11xxxxxx` reserved.

Bit-packing order for LIT indices:
- Each index uses `index_bits` (4/5/6).
- Bits are packed LSB-first into bytes.
- Each LIT block starts on a byte boundary.

### Retransmission (v2)
Receiver sends NACK to sender data port when a frame is incomplete or CRC fails.

Binary NACK:
```
struct NackV2 {
  char   magic[4];        // "GTRN"
  uint8  version;         // 2
  uint8  type;            // 0=missing list, 1=full resend
  uint32 frame_id;
  uint16 missing_count;   // 0 for full resend
  uint16 missing_index[missing_count];
}
```

/**
 * ESP32-S3 UDP Screencast Receiver (RGB332 + RLE/RAW)
 * Driver: Arduino_GFX (ILI9341/ILI9481_18bit/ILI9488/ST7796)
 */

#include <WiFi.h>
#include <WiFiUdp.h>
#include <string.h>
#include <SPI.h>

#include <Arduino_GFX_Library.h>
#if defined(ESP32)
#include <esp_heap_caps.h>
#endif

// ================= 1. 显示参数 =================
#define TFT_MISO   -1
#define TFT_MOSI   13
#define TFT_SCLK   14
#define TFT_CS     10
#define TFT_DC     12
#define TFT_RST    11

const uint8_t ROTATION = 3; // 1/3 为横屏方向
const bool COLOR_SWAP_RB = false;
const bool INVERT_DISPLAY = true;
const bool SWAP_BYTES = false;
const bool USE_SOFT_SPI = false;
const int32_t SPI_FREQUENCY_HZ = 80000000;
const bool USE_FRAME_BUFFER = true;
const bool FORCE_KEY_FRAMES = true;
const bool CLEAR_ON_KEY_FRAME = false;
const bool DROP_INCOMPLETE_FRAMES = true;
const bool DRAW_TILES_IMMEDIATELY = false;
const uint16_t MAX_MISSING_TILES_ABS = 6;
const uint8_t MAX_MISSING_TILES_PCT = 3;
const uint8_t DELTA_FULL_REDRAW_PCT = 10;
const uint8_t MAX_MISSING_TILES_KEY = 2;
const uint16_t SPEED_TEST_MAX_PAYLOAD = 1400;
const uint8_t SPEED_TEST_BURST = 8;
const uint32_t DISPLAY_INTERVAL_MS = 0;
const uint32_t FULL_FRAME_POOL_BYTES = 6 * 1024 * 1024;
const uint32_t STATS_WINDOW_MS = 30000;

// 选择一个驱动：只保留一个为 1
#define DRIVER_ILI9341 0
// ILI9481 使用 Arduino_ILI9481_18bit

#define DRIVER_ILI9481 0
#define DRIVER_ILI9488 0
#define DRIVER_ST7796  1

#if (DRIVER_ILI9341 + DRIVER_ILI9481 + DRIVER_ILI9488 + DRIVER_ST7796) != 1
#error "请选择且仅选择一个驱动 (DRIVER_ILI9341/DRIVER_ILI9481/DRIVER_ILI9488/DRIVER_ST7796)"
#endif

// ================= 2. WiFi 配置 =================
const char* WIFI_SSID = "LIU";
const char* WIFI_PASS = "86071815";
const uint16_t UDP_PORT = 37020;
const uint16_t UDP_CONTROL_PORT = 37021;

// ================= 3. 协议常量 =================
static const uint8_t MAGIC_PACKET[4] = { 'G', 'T', 'S', 'P' };
static const uint8_t MAGIC_FRAME[4] = { 'G', 'T', 'S', 'F' };
static const uint8_t VERSION_V1 = 1;
static const uint8_t VERSION_V2 = 2;
static const uint8_t FLAG_FIRST = 1;
static const uint8_t FLAG_LAST = 2;

static const uint8_t FRAME_TYPE_DELTA = 0;
static const uint8_t FRAME_TYPE_KEY = 1;
static const uint8_t FRAME_TYPE_FULL = 2;
static const uint8_t PIXEL_RGB332 = 0;
static const uint8_t PIXEL_INDEXED = 2;
static const uint8_t TILE_CODEC_RAW = 0;
static const uint8_t TILE_CODEC_RLE = 1;
static const uint8_t FRAME_CODEC_RAW = 0;
static const uint8_t FRAME_CODEC_QOI_PAL = 2;
static const uint8_t NACK_TYPE_MISSING = 0;
static const uint8_t NACK_TYPE_FULL = 1;
static const uint32_t FULL_FRAME_TIMEOUT_MS = 800;
static const uint8_t FULL_FRAME_MAX_RETRY = 6;
static const uint8_t FULL_FRAME_QUEUE_SIZE = 20;
static const uint16_t FULL_FRAME_MAX_CHUNKS = 512;
static const uint16_t FRAME_HEADER_V2_BYTES = 28;
static const uint8_t NACK_MAGIC[4] = { 'G', 'T', 'R', 'N' };
static const uint8_t QOI_MAGIC[4] = { 'G', 'Q', 'O', 'I' };
static const char SPEED_CMD_UP[] = "GT_SPD_UP";
static const char SPEED_CMD_DOWN[] = "GT_SPD_DOWN";
static const char SPEED_CMD_STOP[] = "GT_SPD_STOP";
static const char SPEED_DATA_PREFIX[] = "GT_SPD_DATA";

// ================= 4. 显示对象 =================
#if USE_SOFT_SPI
Arduino_DataBus *bus = new Arduino_SWSPI(TFT_DC, TFT_CS, TFT_SCLK, TFT_MOSI, TFT_MISO);
#else
Arduino_DataBus *bus = new Arduino_ESP32SPI(TFT_DC, TFT_CS, TFT_SCLK, TFT_MOSI, TFT_MISO);
#endif

#if DRIVER_ILI9341
Arduino_GFX *gfx = new Arduino_ILI9341(bus, TFT_RST, ROTATION, false);
#elif DRIVER_ILI9481
Arduino_GFX *gfx = new Arduino_ILI9481_18bit(bus, TFT_RST, ROTATION, false);
#elif DRIVER_ILI9488
Arduino_GFX *gfx = new Arduino_ILI9488(bus, TFT_RST, ROTATION, false);
#elif DRIVER_ST7796
Arduino_GFX *gfx = new Arduino_ST7796(bus, TFT_RST, ROTATION, false);
#else
Arduino_GFX *gfx = nullptr;
#endif

// ================= 5. 全局对象 =================
WiFiUDP udp;
WiFiUDP udpCtrl;

static uint16_t rgb332Lut[256];
static uint16_t tileBuf[16 * 16];
static uint8_t tileBuf8[16 * 16];
static uint8_t tileW = 16;
static uint8_t tileH = 16;
static uint16_t screenW = 0;
static uint16_t screenH = 0;
static uint16_t frameW = 0;
static uint16_t frameH = 0;
static bool loggedFrameSize = false;
static uint32_t currentFrameId = 0;
static bool frameInProgress = false;
static uint32_t frameStartMs = 0;
static uint32_t lastFrameEndMs = 0;
static bool frameLastSeen = false;
static uint32_t frameLastSeenMs = 0;
static const uint32_t FRAME_HOLD_MS = 120;
static const uint32_t FRAME_TIMEOUT_MS = 15000;
static const uint32_t FRAME_LAST_GRACE_MS = 800;
static uint16_t expectedTiles = 0;
static uint16_t receivedTiles = 0;
static uint16_t expectedPackets = 0;
static uint16_t receivedPackets = 0;
static bool loggedSizeMismatch = false;
static bool frameSawLast = false;
static bool hasBaseFrame = false;
static uint8_t currentFrameType = FRAME_TYPE_KEY;
static const uint16_t MAX_CHANGED_TILES = 2400;
static uint16_t changedTiles[MAX_CHANGED_TILES];
static uint16_t changedTileCount = 0;
static uint16_t totalTilesInScreen = 0;
static uint16_t deltaFullRedrawThreshold = 0;
static bool deltaForceFullDraw = false;
static uint16_t *frameBuf = nullptr;
static bool frameBufReady = false;
static bool frameBufInternal = false;
static uint8_t *frameBuf8 = nullptr;
static bool frameBuf8Ready = false;
static uint16_t *lineBuf = nullptr;
struct FullFrameSlot {
  bool inUse;
  bool complete;
  bool lossCounted;
  uint32_t frameId;
  uint32_t frameBytes;
  uint8_t codec;
  uint8_t pixelFormat;
  uint16_t width;
  uint16_t height;
  uint16_t chunkSize;
  uint16_t chunkCount;
  uint16_t receivedCount;
  uint32_t crc32;
  uint32_t startMs;
  uint32_t lastMs;
  uint8_t nackCount;
  uint8_t *data;
  uint8_t chunkFlags[FULL_FRAME_MAX_CHUNKS];
};
static FullFrameSlot fullFrames[FULL_FRAME_QUEUE_SIZE];
static uint8_t fullFrameQueue[FULL_FRAME_QUEUE_SIZE];
static uint8_t fullFrameQueueHead = 0;
static uint8_t fullFrameQueueCount = 0;
static uint8_t fullFrameQueueCapacity = FULL_FRAME_QUEUE_SIZE;
static uint32_t fullFrameBytesMax = 0;
static uint8_t *fullFramePool = nullptr;
static uint32_t fullFramePoolBytes = 0;
static uint32_t fullFrameSlotBytes = 0;
static IPAddress fullFrameSenderIp;
static uint16_t fullFrameSenderPort = 0;
static bool fullFrameModeActive = false;
static bool loggedV2FrameInfo = false;
static uint32_t lastDisplayMs = 0;
static uint32_t statsStartMs = 0;
static uint32_t statsFrameCount = 0;
static bool statsWindowReady = false;
static float statsAvgFps = 0.0f;
static uint32_t statsBytes = 0;
static uint32_t statsLastMs = 0;
static uint32_t statsLastBytes = 0;
static uint32_t statsRxRate = 0;
static uint32_t statsLossExpected = 0;
static uint32_t statsLossMissing = 0;
static uint32_t statsLossLastMs = 0;
static uint32_t statsLossLastExpected = 0;
static uint32_t statsLossLastMissing = 0;
static float statsLossPct = 0.0f;
static uint32_t statsLastDrawMs = 0;
static uint32_t fullFrameCompleteCount = 0;
static uint32_t fullFrameCrcFailCount = 0;
static uint32_t fullFrameDropCount = 0;
static uint32_t fullFrameNackMissingCount = 0;
static uint32_t fullFrameNackFullCount = 0;
static uint32_t fullFrameLastLogMs = 0;
static bool speedTestActive = false;
static bool speedTestDownlink = false;
static uint32_t speedTestStartMs = 0;
static uint32_t speedTestDurationMs = 0;
static uint32_t speedTestBytes = 0;
static uint16_t speedTestPayloadSize = 0;
static uint16_t speedTestTargetPort = 0;
static IPAddress speedTestTargetIp;
static uint8_t speedTestBuffer[sizeof(SPEED_DATA_PREFIX) - 1 + SPEED_TEST_MAX_PAYLOAD];

static uint8_t udpBuffer[1500];

// ================= 6. 工具函数 =================
uint16_t readU16LE(const uint8_t* data, int offset) {
  return (uint16_t)(data[offset] | (data[offset + 1] << 8));
}

uint32_t readU32LE(const uint8_t* data, int offset) {
  return (uint32_t)data[offset] |
         ((uint32_t)data[offset + 1] << 8) |
         ((uint32_t)data[offset + 2] << 16) |
         ((uint32_t)data[offset + 3] << 24);
}

uint16_t maybeSwap(uint16_t color) {
  if (!SWAP_BYTES) return color;
  return (uint16_t)((color >> 8) | (color << 8));
}

uint16_t allowedMissingTiles(uint16_t expected) {
  if (expected < 20) return 0;
  uint16_t pct = (uint16_t)((expected * MAX_MISSING_TILES_PCT) / 100);
  uint16_t allowed = (pct > MAX_MISSING_TILES_ABS) ? pct : MAX_MISSING_TILES_ABS;
  if (allowed >= expected) {
    return (uint16_t)(expected - 1);
  }
  return allowed;
}

void allocateFrameBuffer() {
  if (!USE_FRAME_BUFFER) return;
  size_t pixels = (size_t)screenW * (size_t)screenH;
  frameBufReady = false;
  frameBuf8Ready = false;
  frameBufInternal = false;
#if defined(ESP32)
  if (psramFound()) {
    frameBuf = (uint16_t *)ps_malloc(pixels * sizeof(uint16_t));
  }
  if (frameBuf == nullptr) {
    frameBuf = (uint16_t *)heap_caps_malloc(pixels * sizeof(uint16_t),
                                            MALLOC_CAP_INTERNAL | MALLOC_CAP_DMA);
    if (frameBuf != nullptr) {
      frameBufInternal = true;
    }
  }
  if (frameBuf == nullptr) {
    frameBuf = (uint16_t *)malloc(pixels * sizeof(uint16_t));
  }
#else
  frameBuf = (uint16_t *)malloc(pixels * sizeof(uint16_t));
#endif
  frameBufReady = (frameBuf != nullptr);
  if (frameBufReady) {
    memset(frameBuf, 0, pixels * sizeof(uint16_t));
    Serial.println("Frame buffer: RGB565");
    return;
  }
#if defined(ESP32)
  if (psramFound()) {
    frameBuf8 = (uint8_t *)ps_malloc(pixels);
  } else {
    frameBuf8 = (uint8_t *)malloc(pixels);
  }
#else
  frameBuf8 = (uint8_t *)malloc(pixels);
#endif
  frameBuf8Ready = (frameBuf8 != nullptr);
  if (frameBuf8Ready) {
    memset(frameBuf8, 0, pixels);
    lineBuf = (uint16_t *)malloc(screenW * sizeof(uint16_t));
    if (lineBuf == nullptr) {
      frameBuf8Ready = false;
      free(frameBuf8);
      frameBuf8 = nullptr;
    } else {
      Serial.println("Frame buffer: RGB332");
      return;
    }
  }
  Serial.println("Frame buffer alloc failed, fallback to direct draw.");
}

void clearFrameBuffer() {
  size_t pixels = (size_t)screenW * (size_t)screenH;
  if (frameBufReady) {
    memset(frameBuf, 0, pixels * sizeof(uint16_t));
  }
  if (frameBuf8Ready) {
    memset(frameBuf8, 0, pixels);
  }
}

void buildRgb332Lut() {
  for (int i = 0; i < 256; i++) {
    uint8_t r3 = (i >> 5) & 0x07;
    uint8_t g3 = (i >> 2) & 0x07;
    uint8_t b2 = i & 0x03;
    uint16_t r5 = (uint16_t)((r3 * 31) / 7);
    uint16_t g6 = (uint16_t)((g3 * 63) / 7);
    uint16_t b5 = (uint16_t)((b2 * 31) / 3);
    if (COLOR_SWAP_RB) {
      uint16_t tmp = r5;
      r5 = b5;
      b5 = tmp;
    }
    uint16_t color = (r5 << 11) | (g6 << 5) | b5;
    rgb332Lut[i] = maybeSwap(color);
  }
}

uint16_t normalizePaletteColor(uint16_t color) {
  if (COLOR_SWAP_RB) {
    uint16_t r = (color >> 11) & 0x1F;
    uint16_t g = (color >> 5) & 0x3F;
    uint16_t b = color & 0x1F;
    color = (uint16_t)((b << 11) | (g << 5) | r);
  }
  return maybeSwap(color);
}

void updateRxStats(uint32_t now) {
  if (statsLastMs == 0) {
    statsLastMs = now;
    statsLastBytes = statsBytes;
    return;
  }
  uint32_t elapsed = now - statsLastMs;
  if (elapsed >= 1000) {
    uint32_t bytes = statsBytes - statsLastBytes;
    statsRxRate = (elapsed > 0) ? (bytes * 1000 / elapsed) : bytes;
    statsLastBytes = statsBytes;
    statsLastMs = now;
  }
}

void updateLossStats(uint32_t now) {
  if (statsLossLastMs == 0) {
    statsLossLastMs = now;
    statsLossLastExpected = statsLossExpected;
    statsLossLastMissing = statsLossMissing;
    return;
  }
  uint32_t elapsed = now - statsLossLastMs;
  if (elapsed >= 1000) {
    uint32_t expected = statsLossExpected - statsLossLastExpected;
    uint32_t missing = statsLossMissing - statsLossLastMissing;
    statsLossPct = (expected > 0) ? ((float)missing * 100.0f / (float)expected) : 0.0f;
    statsLossLastExpected = statsLossExpected;
    statsLossLastMissing = statsLossMissing;
    statsLossLastMs = now;
  }
}

void recordFrameDisplayed(uint32_t now) {
  if (statsStartMs == 0) {
    statsStartMs = now;
    statsFrameCount = 0;
    statsWindowReady = false;
  }
  statsFrameCount++;
  uint32_t elapsed = now - statsStartMs;
  if (elapsed >= STATS_WINDOW_MS) {
    statsAvgFps = (elapsed > 0) ? ((float)statsFrameCount * 1000.0f / (float)elapsed) : 0.0f;
    statsFrameCount = 0;
    statsStartMs = now;
    statsWindowReady = true;
  }
}

void drawStatsOverlay(uint32_t now) {
  if (gfx == nullptr) return;
  if ((now - statsLastDrawMs) < 1000) return;
  statsLastDrawMs = now;
  gfx->setTextSize(1);
  gfx->setTextColor(0xFFFF, 0x0000);
  gfx->fillRect(0, 0, 140, 20, 0x0000);
  gfx->setCursor(2, 2);
  if (statsWindowReady) {
    char buf[32];
    snprintf(buf, sizeof(buf), "AVG30:%.1f", statsAvgFps);
    gfx->print(buf);
  } else {
    gfx->print("AVG30: ...");
  }
  gfx->setCursor(2, 12);
  char buf2[32];
  snprintf(buf2, sizeof(buf2), "RX:%luKB/s L:%.1f%%",
           (unsigned long)(statsRxRate / 1024), statsLossPct);
  gfx->print(buf2);
}

bool decodeQoiPalPayload(const uint8_t *data, uint32_t len, uint16_t width, uint16_t height) {
  if (data == nullptr || len < 8) return false;
  if (memcmp(data, QOI_MAGIC, 4) != 0) return false;
  uint8_t paletteSize = data[4];
  uint8_t indexBits = data[5];
  if (paletteSize == 0 || paletteSize > 64) return false;
  if (indexBits < 4 || indexBits > 6) return false;
  if (paletteSize > (uint8_t)(1U << indexBits)) return false;
  uint32_t paletteBytes = (uint32_t)paletteSize * 2;
  uint32_t headerBytes = 8 + paletteBytes;
  if (len < headerBytes) return false;

  uint16_t palette[64];
  const uint8_t *palSrc = data + 8;
  for (uint8_t i = 0; i < paletteSize; i++) {
    palette[i] = normalizePaletteColor(readU16LE(palSrc, i * 2));
  }

  const uint8_t *tokens = data + headerBytes;
  uint32_t tokenLen = len - headerBytes;
  if (tokenLen == 0) return false;

  uint32_t totalPixels = (uint32_t)width * (uint32_t)height;
  uint32_t outIndex = 0;
  uint16_t x = 0;
  uint16_t y = 0;
  uint8_t prevIndex = 0;
  uint16_t *out = frameBufReady ? frameBuf : nullptr;
  if (out == nullptr && lineBuf == nullptr) return false;

  uint32_t pos = 0;
  while (pos < tokenLen && outIndex < totalPixels) {
    uint8_t token = tokens[pos++];
    uint8_t type = (uint8_t)(token >> 6);
    uint8_t count = (uint8_t)((token & 0x3F) + 1);
    if (type == 0) {
      for (uint8_t i = 0; i < count && outIndex < totalPixels; i++) {
        uint8_t idx = (prevIndex < paletteSize) ? prevIndex : 0;
        uint16_t color = palette[idx];
        if (out) {
          out[outIndex] = color;
        } else {
          lineBuf[x] = color;
        }
        outIndex++;
        x++;
        if (x >= width) {
          if (!out) {
            gfx->draw16bitRGBBitmap(0, y, lineBuf, width, 1);
          }
          x = 0;
          y++;
        }
      }
      continue;
    }
    if (type == 1) {
      uint32_t bitsNeeded = (uint32_t)count * (uint32_t)indexBits;
      uint32_t bytesNeeded = (bitsNeeded + 7) / 8;
      if (pos + bytesNeeded > tokenLen) return false;
      const uint8_t *lit = tokens + pos;
      uint32_t bitIndex = 0;
      for (uint8_t i = 0; i < count && outIndex < totalPixels; i++) {
        uint8_t value = 0;
        for (uint8_t b = 0; b < indexBits; b++) {
          uint32_t bit = (uint32_t)((lit[(bitIndex + b) >> 3] >> ((bitIndex + b) & 7)) & 1);
          value = (uint8_t)(value | (bit << b));
        }
        bitIndex += indexBits;
        prevIndex = value;
        uint8_t idx = (value < paletteSize) ? value : 0;
        uint16_t color = palette[idx];
        if (out) {
          out[outIndex] = color;
        } else {
          lineBuf[x] = color;
        }
        outIndex++;
        x++;
        if (x >= width) {
          if (!out) {
            gfx->draw16bitRGBBitmap(0, y, lineBuf, width, 1);
          }
          x = 0;
          y++;
        }
      }
      pos += bytesNeeded;
      continue;
    }
    return false;
  }
  return outIndex == totalPixels;
}

uint32_t calcCrc32(const uint8_t *data, uint32_t len) {
  uint32_t crc = 0xFFFFFFFF;
  for (uint32_t i = 0; i < len; i++) {
    crc ^= data[i];
    for (uint8_t bit = 0; bit < 8; bit++) {
      if (crc & 1) {
        crc = (crc >> 1) ^ 0xEDB88320;
      } else {
        crc >>= 1;
      }
    }
  }
  return ~crc;
}

void resetFullFrameSlot(uint8_t index) {
  fullFrames[index].inUse = false;
  fullFrames[index].complete = false;
  fullFrames[index].lossCounted = false;
  fullFrames[index].frameId = 0;
  fullFrames[index].frameBytes = 0;
  fullFrames[index].codec = 0;
  fullFrames[index].pixelFormat = 0;
  fullFrames[index].width = 0;
  fullFrames[index].height = 0;
  fullFrames[index].chunkSize = 0;
  fullFrames[index].chunkCount = 0;
  fullFrames[index].receivedCount = 0;
  fullFrames[index].crc32 = 0;
  fullFrames[index].startMs = 0;
  fullFrames[index].lastMs = 0;
  fullFrames[index].nackCount = 0;
  memset(fullFrames[index].chunkFlags, 0, sizeof(fullFrames[index].chunkFlags));
}

void initFullFrameQueue() {
  fullFrameQueueHead = 0;
  fullFrameQueueCount = 0;
  fullFrameQueueCapacity = 0;
  fullFramePool = nullptr;
  fullFramePoolBytes = 0;
  fullFrameSlotBytes = 0;
  uint32_t poolSizes[] = {
    FULL_FRAME_POOL_BYTES,
    FULL_FRAME_POOL_BYTES / 2,
    2 * 1024 * 1024,
    1024 * 1024
  };
  for (uint8_t i = 0; i < 4; i++) {
    uint32_t size = poolSizes[i];
    if (size == 0) continue;
#if defined(ESP32)
    if (psramFound()) {
      fullFramePool = (uint8_t *)ps_malloc(size);
    }
#endif
    if (fullFramePool == nullptr) {
      fullFramePool = (uint8_t *)malloc(size);
    }
    if (fullFramePool != nullptr) {
      fullFramePoolBytes = size;
      break;
    }
  }
  if (fullFramePool == nullptr) {
    Serial.println("Full frame pool alloc failed.");
    return;
  }
  fullFrameQueueCapacity = FULL_FRAME_QUEUE_SIZE;
  fullFrameSlotBytes = fullFramePoolBytes / fullFrameQueueCapacity;
  if (fullFrameSlotBytes == 0) {
    Serial.println("Full frame slot size invalid.");
    return;
  }
  fullFrameBytesMax = fullFrameSlotBytes;
  for (uint8_t i = 0; i < fullFrameQueueCapacity; i++) {
    fullFrames[i].data = fullFramePool + (uint32_t)i * fullFrameSlotBytes;
    resetFullFrameSlot(i);
  }
  if (lineBuf == nullptr) {
    lineBuf = (uint16_t *)malloc(screenW * sizeof(uint16_t));
  }
  if (fullFrameQueueCapacity == 0) {
    Serial.println("Full frame queue alloc failed.");
  } else {
    Serial.print("Full frame pool: ");
    Serial.print(fullFramePoolBytes / 1024);
    Serial.println("KB");
    Serial.print("Full frame slot bytes: ");
    Serial.println(fullFrameSlotBytes);
    Serial.print("Full frame queue slots: ");
    Serial.println(fullFrameQueueCapacity);
  }
}

int findFullFrameSlot(uint32_t frameId) {
  for (uint8_t i = 0; i < fullFrameQueueCapacity; i++) {
    if (fullFrames[i].inUse && fullFrames[i].frameId == frameId) {
      return i;
    }
  }
  return -1;
}

void removeFromDisplayQueue(uint8_t slotIndex) {
  if (fullFrameQueueCount == 0 || fullFrameQueueCapacity == 0) return;
  uint8_t newQueue[FULL_FRAME_QUEUE_SIZE];
  uint8_t newCount = 0;
  for (uint8_t i = 0; i < fullFrameQueueCount; i++) {
    uint8_t idx = fullFrameQueue[(fullFrameQueueHead + i) % fullFrameQueueCapacity];
    if (idx == slotIndex) continue;
    newQueue[newCount++] = idx;
  }
  for (uint8_t i = 0; i < newCount; i++) {
    fullFrameQueue[i] = newQueue[i];
  }
  fullFrameQueueHead = 0;
  fullFrameQueueCount = newCount;
}

int allocateFullFrameSlot(uint32_t frameId) {
  for (uint8_t i = 0; i < fullFrameQueueCapacity; i++) {
    if (!fullFrames[i].inUse) {
      resetFullFrameSlot(i);
      fullFrames[i].inUse = true;
      fullFrames[i].frameId = frameId;
      return i;
    }
  }
  uint8_t oldest = 0;
  uint32_t oldestMs = 0xFFFFFFFF;
  for (uint8_t i = 0; i < fullFrameQueueCapacity; i++) {
    if (fullFrames[i].startMs < oldestMs) {
      oldestMs = fullFrames[i].startMs;
      oldest = i;
    }
  }
  removeFromDisplayQueue(oldest);
  resetFullFrameSlot(oldest);
  fullFrames[oldest].inUse = true;
  fullFrames[oldest].frameId = frameId;
  return oldest;
}

void enqueueFullFrame(uint8_t slotIndex) {
  if (fullFrameQueueCapacity == 0) return;
  if (fullFrameQueueCount >= fullFrameQueueCapacity) {
    uint8_t evictIndex = fullFrameQueue[fullFrameQueueHead];
    fullFrameQueueHead = (uint8_t)((fullFrameQueueHead + 1) % fullFrameQueueCapacity);
    fullFrameQueueCount--;
    resetFullFrameSlot(evictIndex);
  }
  uint8_t tail = (uint8_t)((fullFrameQueueHead + fullFrameQueueCount) % fullFrameQueueCapacity);
  fullFrameQueue[tail] = slotIndex;
  fullFrameQueueCount++;
}

void drawFullFrameData(const uint8_t *data, uint16_t width, uint16_t height) {
  if (data == nullptr) return;
  if (width == 0 || height == 0) return;
  if (frameBufReady && frameBufInternal && frameBuf != nullptr && width == screenW && height == screenH) {
    uint32_t total = (uint32_t)width * (uint32_t)height;
    for (uint32_t i = 0; i < total; i++) {
      frameBuf[i] = rgb332Lut[data[i]];
    }
    gfx->draw16bitRGBBitmap(0, 0, frameBuf, width, height);
    return;
  }
  if (lineBuf == nullptr) return;
  for (uint16_t y = 0; y < height; y++) {
    const uint8_t *src = data + (y * width);
    for (uint16_t x = 0; x < width; x++) {
      lineBuf[x] = rgb332Lut[src[x]];
    }
    gfx->draw16bitRGBBitmap(0, y, lineBuf, width, 1);
  }
}

void displayNextFullFrame(uint32_t now) {
  if (fullFrameQueueCount == 0 || fullFrameQueueCapacity == 0) return;
  if ((now - lastDisplayMs) < DISPLAY_INTERVAL_MS) return;
  lastDisplayMs = now;
  uint8_t slotIndex = fullFrameQueue[fullFrameQueueHead];
  FullFrameSlot *slot = &fullFrames[slotIndex];
  fullFrameQueueHead = (uint8_t)((fullFrameQueueHead + 1) % fullFrameQueueCapacity);
  fullFrameQueueCount--;
  if (!slot->inUse || !slot->complete || slot->data == nullptr) {
    resetFullFrameSlot(slotIndex);
    return;
  }
  bool drawn = false;
  if (slot->codec == FRAME_CODEC_RAW && slot->pixelFormat == PIXEL_RGB332) {
    drawFullFrameData(slot->data, slot->width, slot->height);
    drawn = true;
  } else if (slot->codec == FRAME_CODEC_QOI_PAL && slot->pixelFormat == PIXEL_INDEXED) {
    if (decodeQoiPalPayload(slot->data, slot->frameBytes, slot->width, slot->height)) {
      if (frameBufReady) {
        gfx->draw16bitRGBBitmap(0, 0, frameBuf, slot->width, slot->height);
      }
      drawn = true;
    }
  }
  if (drawn) {
    recordFrameDisplayed(now);
    drawStatsOverlay(now);
  }
  resetFullFrameSlot(slotIndex);
}

void sendFullFrameNack(uint32_t frameId, uint8_t type, uint16_t missingCount, const uint16_t *missing) {
  if (fullFrameSenderPort == 0) return;
  if (missingCount > 0 && missing == nullptr) return;
  uint16_t payloadLen = (uint16_t)(12 + missingCount * 2);
  if (payloadLen > sizeof(udpBuffer)) {
    return;
  }
  memcpy(udpBuffer, NACK_MAGIC, 4);
  udpBuffer[4] = VERSION_V2;
  udpBuffer[5] = type;
  udpBuffer[6] = (uint8_t)(frameId & 0xFF);
  udpBuffer[7] = (uint8_t)((frameId >> 8) & 0xFF);
  udpBuffer[8] = (uint8_t)((frameId >> 16) & 0xFF);
  udpBuffer[9] = (uint8_t)((frameId >> 24) & 0xFF);
  udpBuffer[10] = (uint8_t)(missingCount & 0xFF);
  udpBuffer[11] = (uint8_t)((missingCount >> 8) & 0xFF);
  uint16_t offset = 12;
  for (uint16_t i = 0; i < missingCount; i++) {
    uint16_t idx = missing[i];
    udpBuffer[offset++] = (uint8_t)(idx & 0xFF);
    udpBuffer[offset++] = (uint8_t)((idx >> 8) & 0xFF);
  }
  udp.beginPacket(fullFrameSenderIp, fullFrameSenderPort);
  udp.write(udpBuffer, payloadLen);
  udp.endPacket();
}

void requestMissingChunks(uint8_t slotIndex) {
  FullFrameSlot *slot = &fullFrames[slotIndex];
  if (!slot->inUse || slot->complete) return;
  uint16_t missing[FULL_FRAME_MAX_CHUNKS];
  uint16_t missingCount = 0;
  for (uint16_t i = 0; i < slot->chunkCount && i < FULL_FRAME_MAX_CHUNKS; i++) {
    if (slot->chunkFlags[i] == 0) {
      missing[missingCount++] = i;
    }
  }
  if (missingCount == 0) return;
  if (!slot->lossCounted) {
    statsLossExpected += slot->chunkCount;
    statsLossMissing += missingCount;
    slot->lossCounted = true;
  }
  uint16_t maxEntries = (uint16_t)((sizeof(udpBuffer) - 12) / 2);
  if (missingCount > maxEntries) {
    fullFrameNackFullCount++;
    sendFullFrameNack(slot->frameId, NACK_TYPE_FULL, 0, nullptr);
    slot->nackCount++;
    slot->lastMs = millis();
    return;
  }
  fullFrameNackMissingCount++;
  sendFullFrameNack(slot->frameId, NACK_TYPE_MISSING, missingCount, missing);
  slot->nackCount++;
  slot->lastMs = millis();
}

void handleFullFrameTimeouts(uint32_t now) {
  for (uint8_t i = 0; i < fullFrameQueueCapacity; i++) {
    FullFrameSlot *slot = &fullFrames[i];
    if (!slot->inUse || slot->complete) continue;
    if (slot->chunkCount == 0) continue;
    if ((now - slot->lastMs) < FULL_FRAME_TIMEOUT_MS) continue;
    if (slot->nackCount >= FULL_FRAME_MAX_RETRY) {
      if (!slot->lossCounted && slot->chunkCount > 0) {
        uint16_t missing = (slot->receivedCount >= slot->chunkCount) ? 0 : (slot->chunkCount - slot->receivedCount);
        statsLossExpected += slot->chunkCount;
        statsLossMissing += missing;
        slot->lossCounted = true;
      }
      fullFrameDropCount++;
      resetFullFrameSlot(i);
      continue;
    }
    requestMissingChunks(i);
  }
}

bool handleFullFramePacket(uint32_t now, int len) {
  if (fullFrameQueueCapacity == 0) return true;
  uint8_t flags = udpBuffer[5];
  uint16_t headerBytes = readU16LE(udpBuffer, 6);
  uint32_t frameId = readU32LE(udpBuffer, 8);
  uint16_t packetId = readU16LE(udpBuffer, 12);
  uint16_t packetCount = readU16LE(udpBuffer, 14);
  uint16_t payloadLen = readU16LE(udpBuffer, 16);

  if (headerBytes > len) return true;
  int payloadOffset = headerBytes;
  if (payloadOffset + payloadLen > len) {
    payloadLen = len - payloadOffset;
  }

  fullFrameSenderIp = udp.remoteIP();
  fullFrameSenderPort = udp.remotePort();
  fullFrameModeActive = true;

  int slotIndex = findFullFrameSlot(frameId);
  if ((flags & FLAG_FIRST) && headerBytes >= (uint16_t)(18 + FRAME_HEADER_V2_BYTES)) {
    if (memcmp(udpBuffer + 18, MAGIC_FRAME, 4) != 0) return true;
    uint8_t frameVersion = udpBuffer[22];
    uint8_t frameType = udpBuffer[23];
    uint8_t pixelFormat = udpBuffer[24];
    uint8_t codec = udpBuffer[25];
    uint16_t width = readU16LE(udpBuffer, 26);
    uint16_t height = readU16LE(udpBuffer, 28);
    uint32_t frameBytes = readU32LE(udpBuffer, 30);
    uint16_t chunkSize = readU16LE(udpBuffer, 34);
    uint16_t chunkCount = readU16LE(udpBuffer, 36);
    uint32_t crc32 = readU32LE(udpBuffer, 38);

    if (frameVersion != VERSION_V2) return true;
    if (frameType != FRAME_TYPE_FULL) return true;
    if (width != screenW || height != screenH) return true;
    if (frameBytes == 0 || frameBytes > fullFrameBytesMax) return true;
    if (codec == FRAME_CODEC_RAW) {
      if (pixelFormat != PIXEL_RGB332) return true;
      if (frameBytes != (uint32_t)screenW * (uint32_t)screenH) return true;
    } else if (codec == FRAME_CODEC_QOI_PAL) {
      if (pixelFormat != PIXEL_INDEXED) return true;
    } else {
      return true;
    }
    if (chunkSize == 0 || chunkCount == 0) return true;
    if (chunkCount > FULL_FRAME_MAX_CHUNKS) {
      if (!loggedV2FrameInfo) {
        Serial.print("V2 chunk overflow: ");
        Serial.println(chunkCount);
        loggedV2FrameInfo = true;
      }
      return true;
    }
    if (packetCount != chunkCount) {
      chunkCount = packetCount;
    }
    if ((uint32_t)chunkCount * (uint32_t)chunkSize < frameBytes) return true;
    if (!loggedV2FrameInfo) {
      Serial.print("V2 full frame: ");
      Serial.print(width);
      Serial.print("x");
      Serial.print(height);
      Serial.print(" chunk=");
      Serial.print(chunkSize);
      Serial.print(" count=");
      Serial.print(chunkCount);
      Serial.print(" bytes=");
      Serial.print(frameBytes);
      Serial.print(" codec=");
      Serial.println(codec);
      loggedV2FrameInfo = true;
    }

    if (slotIndex < 0) {
      slotIndex = allocateFullFrameSlot(frameId);
    }
    FullFrameSlot *slot = &fullFrames[slotIndex];
    if (!slot->inUse) return true;
    if (slot->frameId != frameId || slot->chunkCount == 0 ||
        slot->frameBytes != frameBytes || slot->chunkSize != chunkSize ||
        slot->chunkCount != chunkCount || slot->crc32 != crc32) {
      resetFullFrameSlot(slotIndex);
      slot->inUse = true;
      slot->frameId = frameId;
      slot->frameBytes = frameBytes;
      slot->codec = codec;
      slot->pixelFormat = pixelFormat;
      slot->width = width;
      slot->height = height;
      slot->chunkSize = chunkSize;
      slot->chunkCount = chunkCount;
      slot->crc32 = crc32;
      slot->startMs = now;
    }
    slot->lastMs = now;
  }

  if (slotIndex < 0) return true;
  FullFrameSlot *slot = &fullFrames[slotIndex];
  if (!slot->inUse || slot->chunkCount == 0) return true;
  if (packetId >= slot->chunkCount) return true;

  uint32_t offset = (uint32_t)packetId * slot->chunkSize;
  if (offset >= slot->frameBytes) return true;
  uint16_t copyLen = payloadLen;
  if (offset + copyLen > slot->frameBytes) {
    copyLen = (uint16_t)(slot->frameBytes - offset);
  }
  if (copyLen == 0) return true;

  if (slot->chunkFlags[packetId] == 0) {
    memcpy(slot->data + offset, udpBuffer + payloadOffset, copyLen);
    slot->chunkFlags[packetId] = 1;
    slot->receivedCount++;
    slot->lastMs = now;
  }

  if (slot->receivedCount >= slot->chunkCount && !slot->complete) {
    uint32_t crc = calcCrc32(slot->data, slot->frameBytes);
    if (crc != slot->crc32) {
      fullFrameCrcFailCount++;
      slot->nackCount++;
      slot->receivedCount = 0;
      memset(slot->chunkFlags, 0, sizeof(slot->chunkFlags));
      fullFrameNackFullCount++;
      sendFullFrameNack(slot->frameId, NACK_TYPE_FULL, 0, nullptr);
      slot->lastMs = now;
      if (slot->nackCount > FULL_FRAME_MAX_RETRY) {
        fullFrameDropCount++;
        resetFullFrameSlot(slotIndex);
      }
      return true;
    }
    slot->complete = true;
    if (!slot->lossCounted) {
      statsLossExpected += slot->chunkCount;
      slot->lossCounted = true;
    }
    fullFrameCompleteCount++;
    enqueueFullFrame(slotIndex);
  }
  return true;
}

uint16_t clampSpeedPayload(uint32_t requested) {
  if (requested < 64) return 64;
  if (requested > SPEED_TEST_MAX_PAYLOAD) return SPEED_TEST_MAX_PAYLOAD;
  return (uint16_t)requested;
}

void sendSpeedTestResponse(const char *message) {
  if (speedTestTargetPort == 0) return;
  udpCtrl.beginPacket(speedTestTargetIp, speedTestTargetPort);
  udpCtrl.write((const uint8_t *)message, strlen(message));
  udpCtrl.endPacket();
}

void startSpeedTest(bool downlink, uint32_t durationMs, uint16_t payloadSize,
                    IPAddress targetIp, uint16_t targetPort) {
  speedTestActive = true;
  speedTestDownlink = downlink;
  speedTestStartMs = millis();
  speedTestDurationMs = (durationMs < 200) ? 200 : durationMs;
  speedTestBytes = 0;
  speedTestPayloadSize = payloadSize;
  speedTestTargetIp = targetIp;
  speedTestTargetPort = targetPort;
  if (speedTestDownlink) {
    size_t prefixLen = sizeof(SPEED_DATA_PREFIX) - 1;
    memcpy(speedTestBuffer, SPEED_DATA_PREFIX, prefixLen);
    for (uint16_t i = 0; i < speedTestPayloadSize; i++) {
      speedTestBuffer[prefixLen + i] = (uint8_t)(i & 0xFF);
    }
  }
  char response[64];
  snprintf(response, sizeof(response), "GT_SPD_ACK,%s,%lu,%u",
           downlink ? "DOWN" : "UP",
           (unsigned long)speedTestDurationMs,
           (unsigned) speedTestPayloadSize);
  sendSpeedTestResponse(response);
}

void finishSpeedTest(uint32_t now) {
  uint32_t elapsed = now - speedTestStartMs;
  char response[64];
  snprintf(response, sizeof(response), "GT_SPD_RESULT,%s,%lu,%lu",
           speedTestDownlink ? "DOWN" : "UP",
           (unsigned long)speedTestBytes,
           (unsigned long)elapsed);
  sendSpeedTestResponse(response);
  speedTestActive = false;
}

void handleSpeedTestTick(uint32_t now) {
  if (!speedTestActive) return;
  if ((now - speedTestStartMs) >= speedTestDurationMs) {
    finishSpeedTest(now);
    return;
  }
  if (!speedTestDownlink) return;
  size_t prefixLen = sizeof(SPEED_DATA_PREFIX) - 1;
  size_t packetLen = prefixLen + speedTestPayloadSize;
  for (uint8_t i = 0; i < SPEED_TEST_BURST; i++) {
    if ((millis() - speedTestStartMs) >= speedTestDurationMs) break;
    udpCtrl.beginPacket(speedTestTargetIp, speedTestTargetPort);
    udpCtrl.write(speedTestBuffer, packetLen);
    udpCtrl.endPacket();
    speedTestBytes += speedTestPayloadSize;
  }
}

void drawTile(uint8_t tileX, uint8_t tileY) {
  int16_t x = tileX * tileW;
  int16_t y = tileY * tileH;
  if (x + tileW > screenW || y + tileH > screenH) return;
  if (USE_FRAME_BUFFER && frameBufReady) {
    uint16_t *dst = frameBuf + (y * screenW + x);
    for (int row = 0; row < tileH; row++) {
      memcpy(dst + (row * screenW), tileBuf + (row * tileW), tileW * sizeof(uint16_t));
    }
  } else if (USE_FRAME_BUFFER && frameBuf8Ready) {
    uint8_t *dst = frameBuf8 + (y * screenW + x);
    for (int row = 0; row < tileH; row++) {
      memcpy(dst + (row * screenW), tileBuf8 + (row * tileW), tileW);
    }
  } else {
    gfx->draw16bitRGBBitmap(x, y, tileBuf, tileW, tileH);
    return;
  }
  if (currentFrameType == FRAME_TYPE_DELTA && !deltaForceFullDraw) {
    if (changedTileCount < MAX_CHANGED_TILES) {
      changedTiles[changedTileCount++] = (uint16_t)((tileY << 8) | tileX);
    } else {
      deltaForceFullDraw = true;
    }
  }
  if (DRAW_TILES_IMMEDIATELY) {
    gfx->draw16bitRGBBitmap(x, y, tileBuf, tileW, tileH);
  }
}

void drawTileFromBuffer(uint8_t tileX, uint8_t tileY) {
  int16_t x = tileX * tileW;
  int16_t y = tileY * tileH;
  if (x + tileW > screenW || y + tileH > screenH) return;
  if (frameBufReady) {
    for (int row = 0; row < tileH; row++) {
      uint16_t *src = frameBuf + ((y + row) * screenW + x);
      gfx->draw16bitRGBBitmap(x, y + row, src, tileW, 1);
    }
  } else if (frameBuf8Ready && lineBuf != nullptr) {
    for (int row = 0; row < tileH; row++) {
      uint8_t *src = frameBuf8 + ((y + row) * screenW + x);
      for (int col = 0; col < tileW; col++) {
        lineBuf[col] = rgb332Lut[src[col]];
      }
      gfx->draw16bitRGBBitmap(x, y + row, lineBuf, tileW, 1);
    }
  }
}

void drawChangedTiles() {
  for (uint16_t i = 0; i < changedTileCount; i++) {
    uint16_t packed = changedTiles[i];
    uint8_t tileX = (uint8_t)(packed & 0xFF);
    uint8_t tileY = (uint8_t)(packed >> 8);
    drawTileFromBuffer(tileX, tileY);
  }
}

bool decodeRaw(const uint8_t* data, uint16_t len) {
  if (len < tileW * tileH) return false;
  for (int i = 0; i < tileW * tileH; i++) {
    uint8_t value = data[i];
    tileBuf[i] = rgb332Lut[value];
    if (USE_FRAME_BUFFER && frameBuf8Ready) {
      tileBuf8[i] = value;
    }
  }
  return true;
}

bool decodeRle(const uint8_t* data, uint16_t len) {
  int outIndex = 0;
  int i = 0;
  while (i + 1 < len && outIndex < tileW * tileH) {
    uint8_t count = data[i++];
    uint8_t value = data[i++];
    for (int c = 0; c < count && outIndex < tileW * tileH; c++) {
      tileBuf[outIndex] = rgb332Lut[value];
      if (USE_FRAME_BUFFER && frameBuf8Ready) {
        tileBuf8[outIndex] = value;
      }
      outIndex++;
    }
  }
  return outIndex == tileW * tileH;
}

void finishFrame(uint32_t now) {
  frameInProgress = false;
  frameLastSeen = false;
  lastFrameEndMs = now;
  if (expectedPackets > 0) {
    uint16_t missingPackets = (receivedPackets >= expectedPackets) ? 0 : (expectedPackets - receivedPackets);
    statsLossExpected += expectedPackets;
    statsLossMissing += missingPackets;
  }
  expectedPackets = 0;
  receivedPackets = 0;
  if (expectedTiles == 0) return;
  if (!frameSawLast) {
    Serial.println("Frame end: timeout");
  }
  if (receivedTiles == 0) {
    Serial.println("Frame empty");
    return;
  }
  uint16_t missingTiles = (receivedTiles >= expectedTiles) ? 0 : (expectedTiles - receivedTiles);
  uint16_t allowedMissing = (currentFrameType == FRAME_TYPE_KEY) ? MAX_MISSING_TILES_KEY : allowedMissingTiles(expectedTiles);
  if (allowedMissing >= expectedTiles) {
    allowedMissing = (expectedTiles > 0) ? (uint16_t)(expectedTiles - 1) : 0;
  }
  if (missingTiles > allowedMissing) {
    Serial.print("Frame drop: ");
    Serial.print(receivedTiles);
    Serial.print("/");
    Serial.print(expectedTiles);
    Serial.print(" missing=");
    Serial.println(missingTiles);
    if (DROP_INCOMPLETE_FRAMES) {
      if (currentFrameType == FRAME_TYPE_DELTA) {
        hasBaseFrame = false;
      }
      return;
    }
  }
  if (currentFrameType == FRAME_TYPE_KEY) {
    hasBaseFrame = true;
  }
  if (DRAW_TILES_IMMEDIATELY) {
    return;
  }
  if (missingTiles > 0) {
    Serial.print("Frame partial: ");
    Serial.print(receivedTiles);
    Serial.print("/");
    Serial.print(expectedTiles);
    Serial.print(" missing=");
    Serial.println(missingTiles);
  }
  if (currentFrameType == FRAME_TYPE_KEY) {
    if (USE_FRAME_BUFFER && frameBufReady) {
      gfx->draw16bitRGBBitmap(0, 0, frameBuf, screenW, screenH);
    } else if (USE_FRAME_BUFFER && frameBuf8Ready && lineBuf != nullptr) {
      for (uint16_t y = 0; y < screenH; y++) {
        uint8_t *src = frameBuf8 + (y * screenW);
        for (uint16_t x = 0; x < screenW; x++) {
          lineBuf[x] = rgb332Lut[src[x]];
        }
        gfx->draw16bitRGBBitmap(0, y, lineBuf, screenW, 1);
      }
    }
  } else {
    if (deltaForceFullDraw && (frameBufReady || frameBuf8Ready)) {
      if (frameBufReady) {
        gfx->draw16bitRGBBitmap(0, 0, frameBuf, screenW, screenH);
      } else if (frameBuf8Ready && lineBuf != nullptr) {
        for (uint16_t y = 0; y < screenH; y++) {
          uint8_t *src = frameBuf8 + (y * screenW);
          for (uint16_t x = 0; x < screenW; x++) {
            lineBuf[x] = rgb332Lut[src[x]];
          }
          gfx->draw16bitRGBBitmap(0, y, lineBuf, screenW, 1);
        }
      }
    } else {
      drawChangedTiles();
    }
  }
  recordFrameDisplayed(now);
  drawStatsOverlay(now);
}

void runSelfTest() {
  gfx->fillScreen(0x0000);
  gfx->setCursor(10, 10);
  gfx->setTextColor(0xFFFF);
  gfx->setTextSize(2);
  gfx->println("欢迎使用GT骑行");
  gfx->println("自检中...");
  delay(600);
  gfx->fillScreen(0xF800);
  delay(400);
  gfx->fillScreen(0x07E0);
  delay(400);
  gfx->fillScreen(0x001F);
  delay(400);
  gfx->fillScreen(0x0000);
}

// ================= 7. 初始化 =================
void setup() {
  Serial.begin(115200);
  Serial.println("GT Screencast Receiver Start");

  if (gfx == nullptr) {
    Serial.println("Display driver not set.");
    while (true) {
      delay(1000);
    }
  }

  Serial.println("GFX begin...");
  gfx->begin(SPI_FREQUENCY_HZ);
  gfx->invertDisplay(INVERT_DISPLAY);
  gfx->fillScreen(0x0000);
  runSelfTest();
  screenW = gfx->width();
  screenH = gfx->height();
  Serial.print("Screen size: ");
  Serial.print(screenW);
  Serial.print("x");
  Serial.println(screenH);

  allocateFrameBuffer();
  buildRgb332Lut();
  initFullFrameQueue();

  WiFi.mode(WIFI_STA);
  WiFi.setSleep(false);
  WiFi.begin(WIFI_SSID, WIFI_PASS);
  Serial.print("Connecting WiFi");
  while (WiFi.status() != WL_CONNECTED) {
    delay(500);
    Serial.print(".");
  }
  Serial.println();
  Serial.print("WiFi connected, IP: ");
  Serial.println(WiFi.localIP());

  udp.begin(UDP_PORT);
  udpCtrl.begin(UDP_CONTROL_PORT);
  Serial.print("UDP listen on port ");
  Serial.println(UDP_PORT);
}

// ================= 8. 主循环 =================
void loop() {
  uint32_t now = millis();
  handleSpeedTestTick(now);
  handleDiscovery();
  handleFullFrameTimeouts(now);
  if (frameInProgress) {
    if (frameLastSeen && (now - frameLastSeenMs) > FRAME_LAST_GRACE_MS) {
      finishFrame(now);
    } else if ((now - frameStartMs) > FRAME_TIMEOUT_MS) {
      finishFrame(now);
    }
  }
  int packetSize = udp.parsePacket();
  while (packetSize > 0) {
    if (packetSize > (int)sizeof(udpBuffer)) {
      udp.read(udpBuffer, sizeof(udpBuffer));
      packetSize = udp.parsePacket();
      continue;
    }
    int len = udp.read(udpBuffer, sizeof(udpBuffer));
    if (len > 0) {
      statsBytes += (uint32_t)len;
    }
    if (len < 18) {
      packetSize = udp.parsePacket();
      continue;
    }
    if (memcmp(udpBuffer, MAGIC_PACKET, 4) != 0) {
      packetSize = udp.parsePacket();
      continue;
    }
    uint8_t version = udpBuffer[4];
    if (version == VERSION_V2) {
      handleFullFramePacket(now, len);
      packetSize = udp.parsePacket();
      continue;
    }
    if (version != VERSION_V1) {
      packetSize = udp.parsePacket();
      continue;
    }

    uint8_t flags = udpBuffer[5];
    uint16_t headerBytes = readU16LE(udpBuffer, 6);
    uint32_t frameId = readU32LE(udpBuffer, 8);
    uint16_t packetCount = readU16LE(udpBuffer, 14);
    uint16_t payloadLen = readU16LE(udpBuffer, 16);
    bool countPacket = false;

    if (headerBytes > len) {
      packetSize = udp.parsePacket();
      continue;
    }
    int payloadOffset = headerBytes;
    if (payloadOffset + payloadLen > len) {
      payloadLen = len - payloadOffset;
    }

    if ((flags & FLAG_FIRST) && headerBytes >= 38) {
      if (frameInProgress) {
        packetSize = udp.parsePacket();
        continue;
      }
      if ((now - lastFrameEndMs) < FRAME_HOLD_MS) {
        packetSize = udp.parsePacket();
        continue;
      }
      if (memcmp(udpBuffer + 18, MAGIC_FRAME, 4) == 0) {
        uint8_t frameType = udpBuffer[23];
        uint8_t pixelFormat = udpBuffer[24];
        uint16_t width = readU16LE(udpBuffer, 26);
        uint16_t height = readU16LE(udpBuffer, 28);
        uint16_t tilesInFrame = readU16LE(udpBuffer, 32);
        tileW = udpBuffer[30];
        tileH = udpBuffer[31];

        if (pixelFormat != PIXEL_RGB332) {
          packetSize = udp.parsePacket();
          continue;
        }
        currentFrameType = frameType;
        changedTileCount = 0;
        if (frameType != FRAME_TYPE_KEY && !hasBaseFrame) {
          packetSize = udp.parsePacket();
          continue;
        }
        if (FORCE_KEY_FRAMES && frameType != FRAME_TYPE_KEY) {
          packetSize = udp.parsePacket();
          continue;
        }
        frameW = width;
        frameH = height;
        expectedTiles = tilesInFrame;
        {
          uint16_t tilesX = (uint16_t)((frameW + tileW - 1) / tileW);
          uint16_t tilesY = (uint16_t)((frameH + tileH - 1) / tileH);
          totalTilesInScreen = (uint16_t)(tilesX * tilesY);
          if (currentFrameType == FRAME_TYPE_DELTA && DELTA_FULL_REDRAW_PCT > 0) {
            deltaFullRedrawThreshold = (uint16_t)((totalTilesInScreen * DELTA_FULL_REDRAW_PCT) / 100);
            if (deltaFullRedrawThreshold == 0) {
              deltaFullRedrawThreshold = 1;
            }
          } else {
            deltaFullRedrawThreshold = 0;
          }
          deltaForceFullDraw = (currentFrameType == FRAME_TYPE_DELTA && deltaFullRedrawThreshold > 0 &&
                                expectedTiles >= deltaFullRedrawThreshold &&
                                (frameBufReady || frameBuf8Ready));
        }
        receivedTiles = 0;
        frameLastSeen = false;
        frameLastSeenMs = 0;
        frameSawLast = false;
        if (!loggedFrameSize) {
          Serial.print("Frame size: ");
          Serial.print(frameW);
          Serial.print("x");
          Serial.print(frameH);
          Serial.print(" tiles=");
          Serial.println(tilesInFrame);
          loggedFrameSize = true;
        }
        if (!loggedSizeMismatch && (frameW != screenW || frameH != screenH)) {
          Serial.print("Size mismatch: screen=");
          Serial.print(screenW);
          Serial.print("x");
          Serial.print(screenH);
          Serial.print(" frame=");
          Serial.print(frameW);
          Serial.print("x");
          Serial.println(frameH);
          loggedSizeMismatch = true;
        }
        currentFrameId = frameId;
        frameInProgress = true;
        frameStartMs = now;
        if (frameType == FRAME_TYPE_KEY || FORCE_KEY_FRAMES) {
          if (CLEAR_ON_KEY_FRAME) {
            if (USE_FRAME_BUFFER && (frameBufReady || frameBuf8Ready)) {
              clearFrameBuffer();
            } else {
              gfx->fillScreen(0x0000);
            }
          }
        }
        expectedPackets = packetCount;
        receivedPackets = 0;
        countPacket = true;
      }
    } else if (frameId != currentFrameId) {
      packetSize = udp.parsePacket();
      continue;
    } else if (!frameInProgress) {
      packetSize = udp.parsePacket();
      continue;
    } else {
      if (expectedPackets == 0) {
        expectedPackets = packetCount;
      }
      countPacket = true;
    }
    if (countPacket && receivedPackets < 0xFFFF) {
      receivedPackets++;
    }
    int index = payloadOffset;
    int payloadEnd = payloadOffset + payloadLen;
    while (index + 6 <= payloadEnd) {
      uint8_t tileX = udpBuffer[index++];
      uint8_t tileY = udpBuffer[index++];
      uint8_t codec = udpBuffer[index++];
      index++; // reserved
      uint16_t dataLen = readU16LE(udpBuffer, index);
      index += 2;
      if (index + dataLen > payloadEnd) break;

      bool decoded = false;
      if (codec == TILE_CODEC_RAW) {
        decoded = decodeRaw(udpBuffer + index, dataLen);
      } else if (codec == TILE_CODEC_RLE) {
        decoded = decodeRle(udpBuffer + index, dataLen);
      }
      if (decoded) {
        drawTile(tileX, tileY);
        if (receivedTiles < 0xFFFF) {
          receivedTiles++;
        }
      }
      index += dataLen;
    }

    if ((flags & FLAG_LAST) && frameId == currentFrameId) {
      frameLastSeen = true;
      frameLastSeenMs = now;
      frameSawLast = true;
    }

    packetSize = udp.parsePacket();
  }
  updateRxStats(now);
  updateLossStats(now);
  if (fullFrameModeActive && (now - fullFrameLastLogMs) >= 2000) {
    fullFrameLastLogMs = now;
    Serial.print("FF ok=");
    Serial.print(fullFrameCompleteCount);
    Serial.print(" crc=");
    Serial.print(fullFrameCrcFailCount);
    Serial.print(" drop=");
    Serial.print(fullFrameDropCount);
    Serial.print(" nackM=");
    Serial.print(fullFrameNackMissingCount);
    Serial.print(" nackF=");
    Serial.println(fullFrameNackFullCount);
  }
  displayNextFullFrame(now);
}

void handleDiscovery() {
  int size = udpCtrl.parsePacket();
  while (size > 0) {
    if (size > (int)sizeof(udpBuffer)) {
      udpCtrl.read(udpBuffer, sizeof(udpBuffer));
      size = udpCtrl.parsePacket();
      continue;
    }
    int len = udpCtrl.read(udpBuffer, sizeof(udpBuffer));
    if (len <= 0) {
      size = udpCtrl.parsePacket();
      continue;
    }
    if (len == 8 && memcmp(udpBuffer, "GT_DSC_1", 8) == 0) {
      char response[64];
      snprintf(response, sizeof(response), "GT_DSC_ACK,%u,ESP32-S3,%u,%u",
               UDP_PORT, screenW, screenH);
      udpCtrl.beginPacket(udpCtrl.remoteIP(), udpCtrl.remotePort());
      udpCtrl.write((const uint8_t *)response, strlen(response));
      udpCtrl.endPacket();
      size = udpCtrl.parsePacket();
      continue;
    }

    size_t dataPrefixLen = sizeof(SPEED_DATA_PREFIX) - 1;
    if (speedTestActive && !speedTestDownlink &&
        len > (int)dataPrefixLen &&
        memcmp(udpBuffer, SPEED_DATA_PREFIX, dataPrefixLen) == 0) {
      speedTestBytes += (uint32_t)(len - dataPrefixLen);
      size = udpCtrl.parsePacket();
      continue;
    }

    if (len >= 7 && memcmp(udpBuffer, "GT_SPD_", 7) == 0) {
      char cmd[64];
      int cmdLen = (len < (int)sizeof(cmd) - 1) ? len : ((int)sizeof(cmd) - 1);
      memcpy(cmd, udpBuffer, cmdLen);
      cmd[cmdLen] = '\0';
      if (strncmp(cmd, SPEED_CMD_STOP, strlen(SPEED_CMD_STOP)) == 0) {
        if (speedTestActive) {
          finishSpeedTest(millis());
        } else {
          const char *idle = "GT_SPD_IDLE";
          udpCtrl.beginPacket(udpCtrl.remoteIP(), udpCtrl.remotePort());
          udpCtrl.write((const uint8_t *)idle, strlen(idle));
          udpCtrl.endPacket();
        }
        size = udpCtrl.parsePacket();
        continue;
      }
      if (speedTestActive || frameInProgress) {
        const char *busy = "GT_SPD_BUSY";
        udpCtrl.beginPacket(udpCtrl.remoteIP(), udpCtrl.remotePort());
        udpCtrl.write((const uint8_t *)busy, strlen(busy));
        udpCtrl.endPacket();
        size = udpCtrl.parsePacket();
        continue;
      }
      if (strncmp(cmd, SPEED_CMD_UP, strlen(SPEED_CMD_UP)) == 0) {
        unsigned long duration = 0;
        unsigned long payload = 0;
        int matched = sscanf(cmd, "GT_SPD_UP,%lu,%lu", &duration, &payload);
        if (matched >= 1) {
          uint16_t payloadSize = clampSpeedPayload(payload > 0 ? payload : 1200);
          startSpeedTest(false, (uint32_t)duration, payloadSize,
                        udpCtrl.remoteIP(), udpCtrl.remotePort());
        }
        size = udpCtrl.parsePacket();
        continue;
      }
      if (strncmp(cmd, SPEED_CMD_DOWN, strlen(SPEED_CMD_DOWN)) == 0) {
        unsigned long duration = 0;
        unsigned long payload = 0;
        int matched = sscanf(cmd, "GT_SPD_DOWN,%lu,%lu", &duration, &payload);
        if (matched >= 1) {
          uint16_t payloadSize = clampSpeedPayload(payload > 0 ? payload : 1200);
          startSpeedTest(true, (uint32_t)duration, payloadSize,
                        udpCtrl.remoteIP(), udpCtrl.remotePort());
        }
        size = udpCtrl.parsePacket();
        continue;
      }
    }

    size = udpCtrl.parsePacket();
  }
}

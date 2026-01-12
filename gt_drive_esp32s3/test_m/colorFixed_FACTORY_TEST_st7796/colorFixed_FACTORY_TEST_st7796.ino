/**
 * ESP32-S3 + ST7796 工厂测试固件 (最终版 - 增强测试)
 * 功能：开机自检，白色背景，红叉校准，几何图形测试
 */

#include <Arduino_GFX_Library.h>

// ================= 颜色定义 =================
#define BLACK   0x0000
#define WHITE   0xFFFF
#define RED     0xF800
#define GREEN   0x07E0
#define BLUE    0x001F
#define YELLOW  0xFFE0
#define CYAN    0x07FF
#define MAGENTA 0xF81F

// ================= 引脚配置 =================
#define TFT_CS    10
#define TFT_RST   11
#define TFT_DC    12
#define TFT_MOSI  13
#define TFT_SCLK  14
#define TFT_MISO  -1 

// ================= 初始化驱动 =================
Arduino_DataBus *bus = new Arduino_ESP32SPI(TFT_DC, TFT_CS, TFT_SCLK, TFT_MOSI, TFT_MISO);

// 初始化: rotation=1 (横屏)
Arduino_GFX *gfx = new Arduino_ST7796(bus, TFT_RST, 1);

void setup() {
  // 1. 启动屏幕
  if (!gfx->begin()) {
    while (1); // 失败则卡死
  }

  // 2. 关键修正：开启反色模式 (保持此设置，因为之前测试有效)
  gfx->invertDisplay(true);

  // 3. 绘制工厂测试界面
  
  // A. 设置白色背景
  gfx->fillScreen(WHITE);

  int w = gfx->width();
  int h = gfx->height();

  // B. 画大红叉 (X) - 检查对角线和线性度
  gfx->drawLine(0, 0, w, h, RED);
  gfx->drawLine(0, h, w, 0, RED);

  // C. 绘制双重黑色边框 (检查边缘是否完整)
  gfx->drawRect(0, 0, w, h, BLACK);
  gfx->drawRect(1, 1, w - 2, h - 2, BLACK);

  // D. 增加几何图形测试 (右上角)
  // 蓝色空心圆
  gfx->drawCircle(w - 50, 50, 30, BLUE);
  // 紫色实心三角形
  gfx->fillTriangle(w - 50, 90, w - 80, 130, w - 20, 130, MAGENTA);

  // E. 显示标题 (黑色文字)
  gfx->setCursor(30, 40);
  gfx->setTextColor(BLACK); // 白底黑字
  gfx->setTextSize(3);
  gfx->println("FACTORY TEST");

  // F. 显示状态
  gfx->setCursor(30, 90);
  gfx->setTextColor(BLUE); // 蓝色状态文字
  gfx->setTextSize(2);
  gfx->println("Screen: ST7796 OK");
  gfx->println("Bg Color: WHITE");
  gfx->println("Check: X & Border");

  // G. 绘制 RGB 色块 (保持色彩准确性检查)
  int y = 180; //稍微往下移一点
  int boxW = 80;
  int boxH = 50;
  
  // RED Block
  gfx->fillRect(30, y, boxW, boxH, RED);
  gfx->setCursor(35, y + 15);
  gfx->setTextColor(WHITE);
  gfx->println("RED");

  // GREEN Block
  gfx->fillRect(120, y, boxW, boxH, GREEN);
  gfx->setCursor(125, y + 15);
  gfx->setTextColor(BLACK);
  gfx->println("GREEN");

  // BLUE Block
  gfx->fillRect(210, y, boxW, boxH, BLUE);
  gfx->setCursor(215, y + 15);
  gfx->setTextColor(WHITE);
  gfx->println("BLUE");
}

void loop() {
  // 测试完成，无需循环，保持静止画面
}
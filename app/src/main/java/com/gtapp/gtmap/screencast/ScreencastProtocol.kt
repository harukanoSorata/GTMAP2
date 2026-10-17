package com.gtapp.gtmap.screencast

object ScreencastProtocol {
    // TCP
    const val TCP_PORT = 63333
    val REQUEST_BYTES = byteArrayOf(
        'J'.code.toByte(),
        'P'.code.toByte(),
        'G'.code.toByte(),
        '\n'.code.toByte()
    )

    // Display
    const val TARGET_WIDTH = 800
    const val TARGET_HEIGHT = 480

    // UDP (GTJP v1)
    const val UDP_DATA_PORT = 37020
    const val KCP_DATA_PORT = 37021
    const val KCP_CONTROL_PORT = 37024
    const val UDP_MAX_PAYLOAD = 1400
    const val UDP_MAX_CHUNKS = 1024
    // UDP实时档：按FEC组节流，压住Wi-Fi短突发，同时把一帧内人为等待控制在约5-7ms。
    const val UDP_PACE_EVERY_PACKETS = 0
    const val UDP_PACE_EVERY_FEC_GROUP = true
    const val UDP_PACE_DELAY_MS = 1L

    val MAGIC_PACKET = byteArrayOf('G'.code.toByte(), 'T'.code.toByte(), 'J'.code.toByte(), 'P'.code.toByte())
    val MAGIC_FRAME = byteArrayOf('G'.code.toByte(), 'T'.code.toByte(), 'J'.code.toByte(), 'F'.code.toByte())
    val MAGIC_KCP = byteArrayOf('G'.code.toByte(), 'T'.code.toByte(), 'J'.code.toByte(), 'K'.code.toByte())
    val MAGIC_CONTROL = byteArrayOf('G'.code.toByte(), 'T'.code.toByte(), 'J'.code.toByte(), 'C'.code.toByte())

    const val VERSION_JPEG: Byte = 1
    const val FLAG_FIRST: Byte = 1
    const val FLAG_LAST: Byte = 2
    const val FLAG_FEC: Byte = 4
    const val FRAME_FLAG_GRAYSCALE: Byte = 1
    const val FRAME_FLAG_ROI: Byte = 2
    const val KCP_FLAG_GRAYSCALE: Byte = 1
    const val KCP_FLAG_ROI: Byte = 2
    const val CONTROL_TYPE_ROI: Byte = 1
    const val CONTROL_TYPE_KCP_RESET: Byte = 2
    const val CONTROL_ROI_DISABLE: Byte = 0
    const val CONTROL_ROI_ENABLE: Byte = 1
    const val CONTROL_KCP_RESET_REQUEST: Byte = 1
    const val CONTROL_KCP_RESET_ACK: Byte = 2

    const val COLORSPACE_RGB565: Byte = 0
    const val TCP_LEN_FLAG_GRAYSCALE = 0x80000000.toInt()
 
    const val PACKET_HEADER_BYTES = 18
    const val FRAME_HEADER_BYTES = 18
    const val FEC_HEADER_BYTES = 4
    const val KCP_HEADER_BYTES = 12
    const val CONTROL_HEADER_BYTES = 8
    const val ROI_HEADER_BYTES = 8
    const val KCP_CONV = 0x11223344

    const val FEC_DATA_SHARDS = 4
    const val FEC_PARITY_SHARDS = 1
}

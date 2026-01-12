package com.gtapp.gtmap.screencast

object ScreencastProtocol {
    val MAGIC_PACKET = byteArrayOf('G'.code.toByte(), 'T'.code.toByte(), 'S'.code.toByte(), 'P'.code.toByte())
    val MAGIC_FRAME = byteArrayOf('G'.code.toByte(), 'T'.code.toByte(), 'S'.code.toByte(), 'F'.code.toByte())

    const val VERSION_V1: Byte = 1
    const val VERSION_V2: Byte = 2

    const val FLAG_FIRST: Byte = 1
    const val FLAG_LAST: Byte = 2

    const val FRAME_TYPE_DELTA: Byte = 0
    const val FRAME_TYPE_KEY: Byte = 1
    const val FRAME_TYPE_FULL: Byte = 2

    const val PIXEL_RGB332: Byte = 0
    const val PIXEL_INDEXED: Byte = 2

    const val TILE_CODEC_RAW: Byte = 0
    const val TILE_CODEC_RLE: Byte = 1
    const val FRAME_CODEC_RAW: Byte = 0
    const val FRAME_CODEC_QOI_PAL: Byte = 2

    val QOI_MAGIC = byteArrayOf('G'.code.toByte(), 'Q'.code.toByte(), 'O'.code.toByte(), 'I'.code.toByte())
    const val QOI_FLAG_DITHER: Byte = 1

    const val PACKET_HEADER_BYTES = 18
    const val FRAME_HEADER_BYTES = 20
    const val FRAME_HEADER_V2_BYTES = 28

    const val CONTROL_PORT = 37021
}

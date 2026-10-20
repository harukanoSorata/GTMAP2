package com.gtapp.gtmap.device.bikelock.ota

import com.gtapp.gtmap.device.bikelock.ota.protocol.OtaNotification
import com.gtapp.gtmap.device.bikelock.ota.protocol.OtaProtocol
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CC 帧编码与通知解析的逐字节断言。
 *
 * 期望字节来自旧工具 `gmDFU.js` 的 `data` 数组与设备端 `ns_dfu_ble.c` 的解析逻辑。
 */
class OtaProtocolTest {

    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

    @Test
    fun gapFrameUsesAcceleratedIntervals() {
        assertArrayEquals(
            bytes(0x01, 0x00, 0x06, 0x00, 0x09, 0x00, 0x03, 0x03, 0xE8),
            OtaProtocol.gapFrame(),
        )
    }

    @Test
    fun gapFrameCanReproduceLegacyThirtyMillis() {
        assertArrayEquals(
            bytes(0x01, 0x00, 0x06, 0x00, 0x18, 0x00, 0x03, 0x03, 0xE8),
            OtaProtocol.gapFrame(maxInterval = 0x0018),
        )
    }

    @Test
    fun mtuFrameRequestsOneHundredThirtyOne() {
        assertArrayEquals(bytes(0x02, 0x00, 0x83), OtaProtocol.mtuFrame())
    }

    @Test
    fun syncInfoFrameCarriesFourBigEndianWords() {
        assertArrayEquals(
            bytes(
                0x03,
                0x00, 0x00, 0xB8, 0x38,
                0x00, 0x00, 0xB9, 0x88,
                0x00, 0x00, 0x3F, 0xAC,
                0x00, 0x00, 0x00, 0x01,
            ),
            OtaProtocol.syncInfoFrame(
                app1Size = 0x0000B838,
                app2Size = 0x0000B988,
                imageUpdateSize = 0x00003FAC,
                imageUpdateVersion = 1,
            ),
        )
    }

    @Test
    fun signatureSizeFrameRequestsOneHundredSixteenBytes() {
        assertArrayEquals(bytes(0x04, 0x00, 0x00, 0x00, 0x74), OtaProtocol.signatureSizeFrame())
    }

    @Test
    fun blockHeaderFrameIsThirteenBytesBigEndian() {
        assertArrayEquals(
            bytes(0x05, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x08, 0x00, 0x11, 0xC8, 0xAD, 0x43),
            OtaProtocol.blockHeaderFrame(offset = 0, length = 2048, crc32 = 0x11C8AD43L),
        )
        assertArrayEquals(
            bytes(0x05, 0x00, 0x00, 0xB8, 0x00, 0x00, 0x00, 0x00, 0x38, 0x5F, 0x1A, 0xA5, 0x9C),
            OtaProtocol.blockHeaderFrame(offset = 0xB800, length = 56, crc32 = 0x5F1AA59CL),
        )
    }

    @Test
    fun validateAndActivateAreSingleByteFrames() {
        assertArrayEquals(bytes(0x06), OtaProtocol.validateFrame())
        assertArrayEquals(bytes(0x07), OtaProtocol.activateFrame())
        assertArrayEquals(bytes(0x08), OtaProtocol.jumpImageUpdateFrame())
    }

    @Test
    fun uuidMatchingAcceptsCanonicalAndCompactForms() {
        assertTrue(OtaProtocol.isDfuServiceUuid(OtaProtocol.DFU_SERVICE_UUID))
        assertTrue(OtaProtocol.isDfuServiceUuid("11110001-1111-1111-1111-111111111111".uppercase()))
        assertTrue(OtaProtocol.isCcCharacteristicUuid(OtaProtocol.CC_CHARACTERISTIC_UUID))
        assertTrue(OtaProtocol.isRcCharacteristicUuid(OtaProtocol.RC_CHARACTERISTIC_UUID))
        assertFalse(OtaProtocol.isDfuServiceUuid("6E401521-B5A3-F393-E0A9-E50E24DCCA9E"))
    }

    @Test
    fun parsesStatusNotifications() {
        val ok = OtaProtocol.parseNotification(bytes(0x05, 0x00))!!
        assertEquals(OtaProtocol.CMD_BLOCK_HEADER, ok.command)
        assertEquals(0, ok.status)
        assertTrue(ok.isOk)

        val crcError = OtaProtocol.parseNotification(bytes(0x05, 0x02))!!
        assertEquals(2, crcError.status)
        assertFalse(crcError.isOk)

        val signatureError = OtaProtocol.parseNotification(bytes(0x04, 0x03))!!
        assertEquals(3, signatureError.status)
        assertEquals(OtaProtocol.CMD_SIGNATURE_SIZE, signatureError.command)
    }

    @Test
    fun parsesVersionNotificationWithSelection() {
        val reply = bytes(
            0x03,
            0x00, 0x00, 0x00, 0x02,
            0x00, 0x00, 0x00, 0x02,
            0x00, 0x00, 0x00, 0x01,
            0x02,
        )
        val notification = OtaProtocol.parseNotification(reply)!!
        assertEquals(OtaProtocol.CMD_SYNC_INFO, notification.command)
        assertTrue(notification.isOk)
        assertEquals(2, notification.selection)
        assertEquals(2, notification.targetSelection)
        assertEquals(2, notification.app1Version)
        assertEquals(2, notification.app2Version)
        assertEquals(1, notification.imageUpdateVersion)
    }

    @Test
    fun versionNotificationDistinguishesNoUpdateAndImageUpdate() {
        val noUpdate = OtaProtocol.parseNotification(
            bytes(0x03, 0, 0, 0, 2, 0, 0, 0, 2, 0, 0, 0, 1, 0x04),
        )!!
        assertTrue(noUpdate.isOk)
        assertTrue(noUpdate.isNoUpdateNeeded)
        assertNull(noUpdate.targetSelection)

        val imageUpdate = OtaProtocol.parseNotification(
            bytes(0x03, 0, 0, 0, 2, 0, 0, 0, 2, 0, 0, 0, 1, 0x03),
        )!!
        assertTrue(imageUpdate.needsImageUpdate)
        assertNull(imageUpdate.targetSelection)

        val illegal = OtaProtocol.parseNotification(
            bytes(0x03, 0, 0, 0, 2, 0, 0, 0, 2, 0, 0, 0, 1, 0x09),
        )!!
        assertFalse(illegal.isOk)
        assertNull(illegal.targetSelection)
    }

    @Test
    fun rejectsTruncatedNotifications() {
        assertNull(OtaProtocol.parseNotification(ByteArray(0)))
        assertNull(OtaProtocol.parseNotification(bytes(0x05)))
        assertNull(OtaProtocol.parseNotification(bytes(0x03, 0x00, 0x00)))
    }

    @Test
    fun notificationConstantsMatchSelectionSemantics() {
        assertEquals(1, OtaNotification.SELECTION_APP1)
        assertEquals(2, OtaNotification.SELECTION_APP2)
        assertEquals(3, OtaNotification.SELECTION_IMAGE_UPDATE)
        assertEquals(4, OtaNotification.SELECTION_NO_UPDATE)
    }
}

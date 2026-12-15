/**
 * 车锁 BLE 协议常量、帧模型与解析。
 *
 * 边界：车锁设备域；禁止与仪表/TBOX 共享协议、适配器或状态机。
 */
package com.gtapp.gtmap.device.bikelock.connection

import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

enum class BikeLockProfile {
    STATIC,
    DYNAMIC,
    STATIC_THEN_DYNAMIC,
    UNSUPPORTED
}

data class BikeLockFrame(
    val version: Int,
    val command: Int,
    val payload: ByteArray
)

data class BikeLockDeviceIdentity(
    val brand: String,
    val version: Int,
    val hostsUpVersion: Int,
    val serialNumber: Int
)

data class BikeLockVehicleState(
    val poweredOn: Boolean? = null,
    val doorsLocked: Boolean? = null,
    val armed: Boolean? = null,
    val hasDirectDoorState: Boolean = false,
    val shakeLevel: Int? = null,
    val autoSensingLevel: Int? = null,
    val alarmEnabled: Boolean? = null,
    val autoLockEnabled: Boolean? = null,
    val leavePowerOff: Boolean? = null,
    val vibrationScanEnabled: Boolean? = null,
    val batteryVoltage: Double? = null,
    val tpmsPressure: Int? = null,
    val tpmsRaw: ByteArray? = null,
    val hasHostSettings: Boolean = false,
)

data class BikeLockDevice(
    val address: String,
    val name: String,
    val profile: BikeLockProfile,
    /** Latest smoothed RSSI; null for system-bonded devices without a scan sample. */
    val rssi: Int? = null,
    val txPower: Int? = null,
    val lastSeenAt: Long = 0L,
)

data class BikeLockSavedDevice(
    val address: String,
    val name: String,
    val profile: BikeLockProfile,
    val systemBonded: Boolean = false,
    val vehicleModelCode: String? = null,
    val vehicleBrand: String? = null,
    val vehicleVersion: Int? = null,
    val vehicleHostsUpVersion: Int? = null,
    val vehiclePageKey: String? = null,
    val vehicleImageAsset: String? = null,
    val identityConfirmedAt: Long = 0L,
    val lastSuccessfulConnectionAt: Long = 0L,
    val lastSelectedAt: Long = 0L
)

object BikeLockProtocol {
    const val SERVICE_UUID = "6E401521-B5A3-F393-E0A9-E50E24DCCA9E"
    const val WRITE_UUID = "6E401522-B5A3-F393-E0A9-E50E24DCCA9E"
    const val NOTIFY_UUID = "6E401523-B5A3-F393-E0A9-E50E24DCCA9E"

    private val staticKey = byteArrayOf(0x05, 0x00, 0x01, 0x66, 0x75, 0x63, 0x6b, 0x0a)
    private val hmacKey = byteArrayOf(
        0x3f, 0x5d, 0x3d, 0xd0.toByte(), 0xac.toByte(), 0xfa.toByte(), 0x50,
        0xcb.toByte(), 0x61, 0xf8.toByte(), 0xef.toByte(), 0x4a, 0x10,
        0x91.toByte(), 0x74, 0xfe.toByte()
    )

    fun profileFor(name: String, serviceMatched: Boolean): BikeLockProfile {
        val normalized = name.uppercase()
        return when {
            normalized.startsWith("DEV") || normalized.startsWith("CAR") || normalized.startsWith("YAKA") || serviceMatched ->
                BikeLockProfile.STATIC_THEN_DYNAMIC
            else -> BikeLockProfile.UNSUPPORTED
        }
    }

    fun staticHandshake(): ByteArray = staticKey.copyOf()

    /** Mirrors the original JS implementation, including its 0xffffffff divisor. */
    fun dynamicHandshake(epochMillis: Long): ByteArray {
        val high = epochMillis / 0xffffffffL
        val low = epochMillis.toInt().toLong() and 0xffffffffL
        val timeBytes = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN)
            .putInt(high.toInt())
            .putInt(low.toInt())
            .array()
        val message = timeBytes.joinToString(separator = "") { (it.toInt() and 0xff).toString() }
        val keyString = hmacKey.joinToString(separator = "") { (it.toInt() and 0xff).toString() }
        val digest = Mac.getInstance("HmacSHA1").run {
            init(SecretKeySpec(keyString.toByteArray(Charsets.UTF_8), "HmacSHA1"))
            doFinal(message.toByteArray(Charsets.UTF_8))
        }
        val offset = digest[19].toInt() and 0x0f
        val code = ((digest[offset].toInt() and 0x7f) shl 24) or
            ((digest[offset + 1].toInt() and 0xff) shl 16) or
            ((digest[offset + 2].toInt() and 0xff) shl 8) or
            (digest[offset + 3].toInt() and 0xff)
        val otp = code % 1_000_000
        return ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN)
            .put(0x05.toByte())
            .put(0x00.toByte())
            .put(0x01.toByte())
            .put(timeBytes)
            .putInt(otp)
            .put(0x0a.toByte())
            .array()
    }

    fun authenticationFrames(
        profile: BikeLockProfile,
        epochMillis: Long = System.currentTimeMillis(),
        systemBonded: Boolean = false
    ): List<ByteArray> =
        when (profile) {
            BikeLockProfile.STATIC -> listOf(staticHandshake())
            BikeLockProfile.DYNAMIC -> listOf(dynamicHandshake(epochMillis))
            // 系统已配对的原生流程只发送固定握手；动态口令只属于免 Bond 直连流程。
            BikeLockProfile.STATIC_THEN_DYNAMIC -> if (systemBonded) {
                listOf(staticHandshake())
            } else {
                listOf(staticHandshake(), dynamicHandshake(epochMillis))
            }
            BikeLockProfile.UNSUPPORTED -> emptyList()
        }

    fun controlFrame(command: Int, payload: ByteArray = byteArrayOf()): ByteArray {
        require(command in 0..0xff) { "command must be one byte" }
        require(payload.size <= 253) { "payload is too large" }
        return ByteArray(payload.size + 4).also { frame ->
            frame[0] = 0x05.toByte()
            frame[1] = 0x00.toByte()
            frame[2] = command.toByte()
            payload.copyInto(frame, destinationOffset = 3)
            frame[frame.lastIndex] = 0x0a.toByte()
        }
    }

    /**
     * BN/WS custom pages use the legacy four-byte command shape from the mini-program:
     * 05 command payload 0A. It is intentionally separate from the standard 05 00 command
     * payload 0A frame so a vendor page cannot silently use the wrong protocol.
     */
    fun shortControlFrame(command: Int, payload: ByteArray = byteArrayOf()): ByteArray {
        require(command in 0..0xff) { "command must be one byte" }
        require(payload.size <= 254) { "payload is too large" }
        return ByteArray(payload.size + 3).also { frame ->
            frame[0] = 0x05.toByte()
            frame[1] = command.toByte()
            payload.copyInto(frame, destinationOffset = 2)
            frame[frame.lastIndex] = 0x0a.toByte()
        }
    }

    fun deviceInfoQueryFrame(): ByteArray = controlFrame(0x10, byteArrayOf(0x01))

    /**
     * Product model code.
     *
     * GT models encode both the protocol version and host generation:
     * 01/02 = legacy GT12, 01/03 = GT13. Product now exposes GT13 for both.
     * Other vendors keep the existing brand + hostsUp code.
     */
    fun modelCode(identity: BikeLockDeviceIdentity): String {
        val brand = identity.brand.trim().uppercase()
        if (brand == "GT") {
            val version = identity.version.coerceAtLeast(0)
            val hostsUp = identity.hostsUpVersion.coerceAtLeast(0)
            val code = "GT$version$hostsUp"
            // Current GT12 field units are promoted to the GT13 product code.
            // New 01/03 firmware already produces GT13 naturally.
            return if (code == "GT12") "GT13" else code
        }
        return brand + identity.hostsUpVersion.coerceAtLeast(0).toString().padStart(2, '0')
    }

    fun vehicleStateQueryFrame(): ByteArray = controlFrame(0x30)

    fun hostStateQueryFrame(): ByteArray = controlFrame(0x14, byteArrayOf(0x01))

    fun hostSettingsQueryFrame(): ByteArray = controlFrame(0x1F, byteArrayOf(0x01))

    /**
     * 蓝牙模组配置帧：55 AA 00 CMD 00 LEN DATA CRC。
     * CRC = 前面所有字节求和 mod 256。
     */
    fun moduleConfigFrame(command: Int, data: ByteArray): ByteArray {
        val header = byteArrayOf(
            0x55,
            0xAA.toByte(),
            0x00,
            command.toByte(),
            0x00,
            data.size.toByte(),
        )
        val body = header + data
        val crc = body.sumOf { it.toInt() and 0xff } and 0xff
        return body + crc.toByte()
    }

    fun broadcastNameFrame(name: String): ByteArray {
        val data = name.toByteArray(Charsets.UTF_8).copyOfRange(0, minOf(6, name.toByteArray(Charsets.UTF_8).size))
        return moduleConfigFrame(0x21, data)
    }

    fun parseModuleConfigReply(frame: ByteArray): Pair<Int, Boolean>? {
        if (frame.size < 8 || (frame[0].toInt() and 0xff) != 0x55 ||
            (frame[1].toInt() and 0xff) != 0xBB
        ) return null
        val command = frame[3].toInt() and 0xff
        return command to (frame[6].toInt() and 0xff == 0x01)
    }

    fun legacyHostStateQueryFrame(): ByteArray = shortControlFrame(0xba, byteArrayOf(0x01))

    fun parseVehicleStateResponse(bytes: ByteArray): BikeLockVehicleState? {
        if (bytes.size < 4 || bytes[0].toInt() and 0xff != 0x05 || bytes.last().toInt() and 0xff != 0x0a) {
            return null
        }
        val command = bytes[1].toInt() and 0xff
        if (command == 0xba) {
            return bytes.getOrNull(5)?.let { BikeLockVehicleState(poweredOn = it.toInt() != 0) }
        }
        val length = bytes[2].toInt() and 0xff
        if (3 + length >= bytes.size || bytes[3 + length].toInt() and 0xff != 0x0a) return null
        val payload = bytes.copyOfRange(3, 3 + length)
        return when (command) {
            0x30 -> if (payload.size >= 5) {
                BikeLockVehicleState(
                    poweredOn = payload[0].toInt() != 0,
                    doorsLocked = payload[1].toInt() != 0,
                    armed = payload[4].toInt() != 0,
                    hasDirectDoorState = true
                )
            } else null
            0x14 -> if (payload.size >= 3) {
                val systemBits = payload[2].toInt() and 0xff
                BikeLockVehicleState(
                    poweredOn = systemBits and 0x02 != 0,
                    armed = systemBits and 0x04 != 0,
                    batteryVoltage = if (payload[0].toInt() and 0xff == 0xFF &&
                        payload[1].toInt() and 0xff == 0xFF
                    ) {
                        null
                    } else {
                        (payload[0].toInt() and 0xff) + (payload[1].toInt() and 0xff) / 10.0
                    },
                )
            } else null
            0x1F -> if (payload.size >= 2) {
                val first = payload[0].toInt() and 0xff
                val second = payload[1].toInt() and 0xff
                BikeLockVehicleState(
                    shakeLevel = second and 0x03,
                    autoSensingLevel = (second shr 2) and 0x07,
                    alarmEnabled = second and 0x20 != 0,
                    autoLockEnabled = second and 0x40 != 0,
                    leavePowerOff = first and 0x03 != 0,
                    vibrationScanEnabled = second and 0x80 != 0,
                    hasHostSettings = true,
                )
            } else null
            0x72 -> if (payload.size >= 11) {
                BikeLockVehicleState(
                    tpmsPressure = payload[8].toInt() and 0xff,
                    tpmsRaw = payload.copyOf(),
                )
            } else null
            else -> null
        }
    }

    fun parseDeviceInfoResponse(bytes: ByteArray): BikeLockDeviceIdentity? {
        if (bytes.size < 8 || bytes[0].toInt() and 0xff != 0x05 || bytes[1].toInt() and 0xff != 0x10) {
            return null
        }
        val length = bytes[2].toInt() and 0xff
        if (length < 4 || 3 + length >= bytes.size || bytes[3 + length].toInt() and 0xff != 0x0a) {
            return null
        }
        val payload = bytes.copyOfRange(3, 3 + length)
        val brand = String(payload, 3, payload.size - 3, Charsets.US_ASCII)
            .trim('\u0000', ' ', '\r', '\n')
        if (brand.isBlank()) return null
        return BikeLockDeviceIdentity(
            brand = brand,
            version = payload[1].toInt() and 0xff,
            hostsUpVersion = payload[2].toInt() and 0xff,
            serialNumber = payload[0].toInt() and 0xff
        )
    }

    fun pairingPasswordFrame(password: String): ByteArray {
        require(password.matches(Regex("\\d{6}"))) { "配对密码必须是6位数字" }
        return byteArrayOf(0x05, 0x06, 0xac.toByte()) +
            password.toByteArray(Charsets.US_ASCII) + byteArrayOf(0x0a)
    }

    fun pairingModeFrame(): ByteArray = byteArrayOf(0x05, 0x01, 0xab.toByte(), 0x01, 0x0a)

    fun parseFrame(bytes: ByteArray): BikeLockFrame? {
        if (bytes.size < 4 || bytes.first().toInt() and 0xff != 0x05 || bytes.last().toInt() and 0xff != 0x0a) {
            return null
        }
        return BikeLockFrame(
            version = bytes[1].toInt() and 0xff,
            command = bytes[2].toInt() and 0xff,
            payload = bytes.copyOfRange(3, bytes.lastIndex)
        )
    }
}


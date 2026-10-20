package com.gtapp.gtmap.device.bikelock.ota

import com.gtapp.gtmap.device.bikelock.ota.engine.OtaError
import com.gtapp.gtmap.device.bikelock.ota.engine.OtaProgress
import com.gtapp.gtmap.device.bikelock.ota.engine.OtaResult
import com.gtapp.gtmap.device.bikelock.ota.engine.OtaSession
import com.gtapp.gtmap.device.bikelock.ota.engine.OtaStep
import com.gtapp.gtmap.device.bikelock.ota.protocol.OtaCrc32
import com.gtapp.gtmap.device.bikelock.ota.protocol.OtaProtocol
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 8 步状态机：正常路径、设备拒绝、超时、并发启动、取消。 */
class OtaSessionStateMachineTest {

    private val pkg = syntheticPackage()

    private fun commandOf(frame: ByteArray): Int = frame[0].toInt() and 0xFF

    @Test
    fun happyPathWritesExpectedFrameSequence() = runBlocking {
        val transport = FakeOtaGattTransport(selection = 2)
        val progress = mutableListOf<OtaProgress>()
        val session = OtaSession(transport, instantTiming, onProgress = { progress += it })

        val result = session.run(pkg)

        assertTrue(result is OtaResult.Success)
        assertEquals(2, (result as OtaResult.Success).selection)
        assertEquals(OtaProtocol.GATT_MTU, transport.lastMtuTarget)
        assertEquals(
            listOf(1, 2, 3, 4, 5, 6, 7),
            transport.ccFrames.map(::commandOf),
        )
        assertEquals(
            OtaProtocol.syncInfoFrame(pkg.config.app1Size, pkg.config.app2Size, pkg.config.imageUpdateSize, pkg.config.imageUpdateVersion).toList(),
            transport.ccFrames[2].toList(),
        )
        // 第一个 RC 写是 116 字节 dfu_setting.dat
        assertEquals(pkg.dfuSettingBytes.size, transport.rcWrites.first().size)
        assertTrue(pkg.dfuSettingBytes.contentEquals(transport.rcWrites.first()))

        // selection=2 → 传 APP2（400B）：128 + 128 + 128 + 16
        val app2Chunks = transport.rcWrites.drop(1)
        assertEquals(listOf(128, 128, 128, 16), app2Chunks.map { it.size })
        assertEquals(400, app2Chunks.sumOf { it.size })
        var cursor = 0
        app2Chunks.forEach { chunk ->
            assertTrue(chunk.contentEquals(pkg.app2.copyOfRange(cursor, cursor + chunk.size)))
            cursor += chunk.size
        }

        // 块头帧：offset=0 len=400 crc=CRC(app2)
        val blockHeader = transport.ccFrames[4]
        assertEquals(13, blockHeader.size)
        assertEquals(0x00000000, readInt(blockHeader, 1))
        assertEquals(400, readInt(blockHeader, 5))
        assertEquals(OtaCrc32.of(pkg.app2).toInt(), readInt(blockHeader, 9))

        assertEquals(OtaStep.DONE, progress.last().step)
        assertEquals(100, progress.last().percent)
        assertTrue(progress.any { it.step == OtaStep.SEND_BLOCKS && it.blockCount == 1 })
        // ACTIVATE 提前上报，供上层标记"预期断线"
        assertTrue(progress.any { it.step == OtaStep.ACTIVATE })
    }

    @Test
    fun selectionOneSendsApp1() = runBlocking {
        val transport = FakeOtaGattTransport(selection = 1)
        val session = OtaSession(transport, instantTiming)

        val result = session.run(pkg)

        assertEquals(1, (result as OtaResult.Success).selection)
        val app1Chunks = transport.rcWrites.drop(1)
        assertEquals(listOf(128, 128, 44), app1Chunks.map { it.size })
        assertEquals(OtaCrc32.of(pkg.app1).toInt(), readInt(transport.ccFrames[4], 9))
    }

    @Test
    fun reportsNoUpdateNeeded() = runBlocking {
        val transport = FakeOtaGattTransport(selection = 4)
        val session = OtaSession(transport, instantTiming)

        val result = session.run(pkg)

        assertEquals(OtaResult.NoUpdateNeeded, result)
        assertEquals(listOf(1, 2, 3), transport.ccFrames.map(::commandOf))
        assertTrue(transport.rcWrites.isEmpty())
    }

    @Test
    fun reportsImageUpdateRequired() = runBlocking {
        val transport = FakeOtaGattTransport(selection = 3)
        val session = OtaSession(transport, instantTiming)

        val result = session.run(pkg)

        assertEquals(OtaResult.ImageUpdateRequired(3), result)
        assertEquals(listOf(1, 2, 3), transport.ccFrames.map(::commandOf))
    }

    @Test
    fun failsWhenNegotiatedMtuIsTooSmall() = runBlocking {
        val transport = FakeOtaGattTransport(mtu = 120)
        val session = OtaSession(transport, instantTiming)

        val result = session.run(pkg)

        val failed = result as OtaResult.Failed
        assertEquals(OtaStep.PREPARE, failed.step)
        assertEquals(OtaError.MtuTooSmall(120), failed.error)
        assertTrue(transport.ccFrames.isEmpty())
    }

    @Test
    fun failsOnGapAckTimeout() = runBlocking {
        val transport = FakeOtaGattTransport().apply { suppressedCommands += OtaProtocol.CMD_SET_GAP }
        val session = OtaSession(transport, instantTiming)

        val result = session.run(pkg)

        val failed = result as OtaResult.Failed
        assertEquals(OtaStep.SET_GAP, failed.step)
        assertEquals(OtaError.StepTimeout(OtaStep.SET_GAP, OtaProtocol.CMD_SET_GAP), failed.error)
        assertEquals(listOf(1), transport.ccFrames.map(::commandOf))
    }

    @Test
    fun failsWhenSignatureRejected() = runBlocking {
        val transport = FakeOtaGattTransport(signatureStatus = 3)
        val session = OtaSession(transport, instantTiming)

        val result = session.run(pkg)

        val failed = result as OtaResult.Failed
        assertEquals(OtaStep.SEND_SIGNATURE, failed.step)
        assertEquals(OtaError.DeviceRejected(OtaStep.SEND_SIGNATURE, 3), failed.error)
    }

    @Test
    fun failsWhenBlockCrcRejected() = runBlocking {
        val transport = FakeOtaGattTransport(blockStatus = 2)
        val session = OtaSession(transport, instantTiming)

        val result = session.run(pkg)

        val failed = result as OtaResult.Failed
        assertEquals(OtaStep.SEND_BLOCKS, failed.step)
        assertEquals(OtaError.DeviceRejected(OtaStep.SEND_BLOCKS, 2), failed.error)
        assertFalse(transport.ccFrames.map(::commandOf).contains(OtaProtocol.CMD_VALIDATE))
    }

    @Test
    fun failsWhenRcWriteFails() = runBlocking {
        val transport = FakeOtaGattTransport(rcFailAtWriteIndex = 2)
        val session = OtaSession(transport, instantTiming)

        val result = session.run(pkg)

        val failed = result as OtaResult.Failed
        assertEquals(OtaStep.SEND_BLOCKS, failed.step)
        assertEquals(OtaError.WriteFailed, failed.error)
    }

    @Test
    fun rejectsConcurrentStart() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val transport = FakeOtaGattTransport(gapGate = gate)
        val session = OtaSession(transport, instantTiming)

        var first: OtaResult? = null
        val job = launch { first = session.run(pkg) }
        while (!session.isRunning) delay(5)

        val second = session.run(pkg)
        val busy = second as OtaResult.Failed
        assertEquals(OtaStep.PREPARE, busy.step)
        assertEquals(OtaError.Busy, busy.error)

        gate.complete(Unit)
        job.join()
        assertNotNull(first)
        assertTrue(first is OtaResult.Success)
        // 只发过一套 0x01，证明没有双启动
        assertEquals(1, transport.ccFrames.count { commandOf(it) == OtaProtocol.CMD_SET_GAP })
    }

    @Test
    fun cancelDuringBlocksStopsBeforeValidate() = runBlocking {
        val transport = FakeOtaGattTransport(selection = 2)
        lateinit var session: OtaSession
        var requested = false
        session = OtaSession(
            transport = transport,
            timing = instantTiming,
            onProgress = { progress ->
                if (!requested && progress.step == OtaStep.SEND_BLOCKS && progress.sentBytes > 0) {
                    requested = true
                    session.cancel()
                }
            },
        )

        val result = session.run(pkg)

        assertTrue(result is OtaResult.Cancelled)
        val commands = transport.ccFrames.map(::commandOf)
        assertFalse(commands.contains(OtaProtocol.CMD_VALIDATE))
        assertFalse(commands.contains(OtaProtocol.CMD_ACTIVATE))
        assertFalse(session.isRunning)
    }

    @Test
    fun sequentialRunsAreAllowed() = runBlocking {
        val transport = FakeOtaGattTransport(selection = 2)
        val session = OtaSession(transport, instantTiming)

        assertTrue(session.run(pkg) is OtaResult.Success)
        assertTrue(session.run(pkg) is OtaResult.Success)
        assertEquals(2, transport.ccFrames.count { commandOf(it) == OtaProtocol.CMD_ACTIVATE })
    }

    private fun readInt(bytes: ByteArray, offset: Int): Int =
        java.nio.ByteBuffer.wrap(bytes, offset, 4).order(java.nio.ByteOrder.BIG_ENDIAN).int
}

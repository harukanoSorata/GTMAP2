/**
 * OTA 传输层抽象（测试缝）。
 *
 * 边界：BLE 模组 OTA 设备域。
 * - 实现方（[com.gtapp.gtmap.device.bikelock.ota.transport.BikeLockOtaTransport]）负责 Android GATT 细节；
 * - 状态机（[com.gtapp.gtmap.device.bikelock.ota.engine.OtaSession]）只依赖本接口，可在 JVM 单测中用 Fake 替换。
 *
 * 契约：
 * - 所有方法 `suspend`，失败返回 `false`/`null` 而不是抛异常（断线等致命问题由实现方记录并在后续调用返回 false）；
 * - [writeCc] 内部应保证"写完 + 必要间隔"后才返回；
 * - [writeRc] 内部应保证 RC 包间隔（≥35ms）后才返回；
 * - [awaitNotification] 必须是**粘性**的：等待者在发命令之前建立也能拿到已到达的通知。
 */
package com.gtapp.gtmap.device.bikelock.ota.transport

import com.gtapp.gtmap.device.bikelock.ota.protocol.OtaNotification

interface OtaGattTransport {

    /** 当前链路是否还可写（即 App 无配对控车的已认证会话是否仍在线）。 */
    val isConnected: Boolean

    /** 释放传输资源（只摘监听，不关闭 App 的 GATT 会话——会话归 Coordinator 所有）。 */
    fun close()

    /** 请求 MTU 并返回实际协商值；低于 131 时状态机直接失败（不拆包）。 */
    suspend fun ensureMtu(target: Int): Int

    /** 在同一 GATT 连接上二次发现 NS-IUS 服务与 CC/RC 特征。 */
    suspend fun discoverChannels(): Boolean

    /** 订阅 CC 通知（写 CCCD 并等待 onDescriptorWrite）。 */
    suspend fun subscribeCc(): Boolean

    /** 写 CC 帧（Write Request）；内部含写后间隔。 */
    suspend fun writeCc(frame: ByteArray): Boolean

    /** 写 RC 数据（Write Without Response）；内部含包间隔。 */
    suspend fun writeRc(bytes: ByteArray): Boolean

    /** 等待指定命令的通知；超时返回 null。 */
    suspend fun awaitNotification(command: Int, timeoutMillis: Long): OtaNotification?
}

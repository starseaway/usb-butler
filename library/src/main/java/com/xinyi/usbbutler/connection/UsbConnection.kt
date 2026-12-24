package com.xinyi.usbbutler.connection

import android.hardware.usb.UsbConfiguration
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import com.xinyi.usbbutler.callback.UsbChangeListener
import com.xinyi.usbbutler.callback.UsbStatePublisher
import com.xinyi.usbbutler.connection.state.UsbConnectionState
import com.xinyi.usbbutler.device.UsbDevices
import com.xinyi.usbbutler.device.model.UsbDeviceId
import com.xinyi.usbbutler.error.UsbException
import com.xinyi.usbbutler.permission.UsbPermission
import com.xinyi.usbbutler.transfer.UsbTransfer
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 一个 USB 设备的独立连接
 *
 * - 管理连接生命周期、接口声明及设备配置。
 * - 通过 [mTransfer] 访问该连接的端点传输。
 * - 接口声明、释放、配置切换与连接关闭统一在底层连接对象上同步。
 *
 * @property device 当前连接对应的系统 USB 设备
 * @property connection 系统 USB 设备连接
 * @param defaultChunkSize 默认 Bulk 写入分块大小
 *
 * @author 杨耿雷
 * @date 2026/12/22 16:39
 */
class UsbConnection private constructor(
    val device: UsbDevice,
    private val connection: UsbDeviceConnection,
    defaultChunkSize: Int
) : Closeable {

    companion object {

        /**
         * 打开已接入且已授权的设备
         *
         * @param usbManager 系统 USB 服务
         * @param device 目标 USB 设备
         * @param defaultChunkSize 默认 Bulk 写入分块大小
         * @return 独立的设备连接
         */
        internal fun open(usbManager: UsbManager, device: UsbDevice, defaultChunkSize: Int): UsbConnection {
            val deviceId = UsbDeviceId.from(device)
            if (!UsbDevices.isAttached(usbManager, deviceId)) {
                throw UsbException.DeviceNotFound(deviceId)
            }
            if (!UsbPermission.hasPermission(usbManager, device)) {
                throw UsbException.PermissionDenied(deviceId)
            }

            val connection = usbManager.openDevice(device) ?: throw UsbException.ConnectionFailed(deviceId)
            return UsbConnection(device, connection, defaultChunkSize)
        }
    }

    /**
     * 当前连接对应的稳定设备标识
     */
    val mDeviceId: UsbDeviceId = UsbDeviceId.from(device)

    /**
     * 当前连接的读写入口
     */
    val mTransfer: UsbTransfer by lazy {
        UsbTransfer(connection, defaultChunkSize, ::checkOpen)
    }

    /**
     * 当前连接已经声明的 USB 接口
     */
    private val mClaimedInterfaces = linkedSetOf<UsbInterface>()

    /**
     * 连接是否已经关闭
     */
    private val isClosed = AtomicBoolean(false)

    /**
     * 连接状态及变化回调
     */
    private val mMutableState = UsbStatePublisher(UsbConnectionState.OPEN)

    /**
     * 当前连接状态快照
     */
    val state: UsbConnectionState
        get() = mMutableState.value

    /**
     * 观察当前连接状态及后续变化
     *
     * @param listener 主线程状态回调
     * @return 可关闭的订阅
     */
    fun observeState(listener: UsbChangeListener<UsbConnectionState>): Closeable = mMutableState.subscribe(listener)

    /**
     * 当前连接是否保持打开状态
     */
    val isOpen: Boolean
        get() = mMutableState.value == UsbConnectionState.OPEN

    /**
     * 声明 USB 接口
     *
     * 已声明的同一接口不会重复操作。
     *
     * @param usbInterface 需要声明的 USB 接口
     * @param force 是否强制断开内核驱动占用
     * @throws UsbException.Disconnected 连接已经关闭时抛出
     * @throws UsbException.InterfaceClaimFailed 系统拒绝声明接口时抛出
     */
    fun claimInterface(usbInterface: UsbInterface, force: Boolean = true) {
        synchronized(connection) {
            checkOpen()
            if (usbInterface in mClaimedInterfaces) {
                return
            }

            if (!connection.claimInterface(usbInterface, force)) {
                throw UsbException.InterfaceClaimFailed(usbInterface.id)
            }
            mClaimedInterfaces += usbInterface
        }
    }

    /**
     * 释放 USB 接口
     *
     * @param usbInterface 需要释放的 USB 接口
     */
    fun releaseInterface(usbInterface: UsbInterface) {
        synchronized(connection) {
            if (isClosed.get() || usbInterface !in mClaimedInterfaces) {
                return
            }

            connection.releaseInterface(usbInterface)
            mClaimedInterfaces -= usbInterface
        }
    }

    /**
     * 切换接口的 alternate setting
     *
     * Android 5.0 以下不支持该公共 API，直接返回 false。
     *
     * @param usbInterface 需要切换的 USB 接口
     * @return true 表示系统切换成功
     */
    fun selectInterface(usbInterface: UsbInterface): Boolean = synchronized(connection) {
        checkOpen()
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && connection.setInterface(usbInterface)
    }

    /**
     * 切换 USB 设备配置
     *
     * Android 5.0 以下不支持该公共 API，直接返回 false。
     *
     * @param configuration 目标 USB 配置
     * @return true 表示系统切换成功
     */
    fun selectConfiguration(configuration: UsbConfiguration): Boolean = synchronized(connection) {
        checkOpen()
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && connection.setConfiguration(configuration)
    }

    /**
     * 主动关闭连接并释放全部已声明接口
     */
    override fun close() {
        if (!isClosed.compareAndSet(false, true)) {
            return
        }

        synchronized(connection) {
            releaseClaimedInterfaces()
            try {
                connection.close()
            } finally {
                mMutableState.update(UsbConnectionState.CLOSED)
            }
        }
    }

    /**
     * 释放当前连接已经声明的全部接口
     */
    private fun releaseClaimedInterfaces() {
        mClaimedInterfaces.forEach { usbInterface ->
            runCatching {
                connection.releaseInterface(usbInterface)
            }
        }
        mClaimedInterfaces.clear()
    }

    /**
     * 检查连接是否仍然可用
     *
     * @throws UsbException.Disconnected 连接已经关闭或断开时抛出
     */
    private fun checkOpen() {
        if (!isOpen) {
            throw UsbException.Disconnected(mDeviceId)
        }
    }
}
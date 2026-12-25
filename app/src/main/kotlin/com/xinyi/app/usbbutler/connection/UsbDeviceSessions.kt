package com.xinyi.app.usbbutler.connection

import android.hardware.usb.UsbDevice
import android.os.Handler
import android.os.Looper
import com.xinyi.usbbutler.UsbButler
import com.xinyi.usbbutler.device.model.UsbDeviceId
import com.xinyi.usbbutler.storage.drive.UsbDrive
import java.io.Closeable
import kotlin.concurrent.thread

/**
 * 管理 Demo 页面持有的 USB 会话及其操作状态
 *
 * @author 杨耿雷
 * @date 2026/12/24 17:47
 */
internal class UsbDeviceSessions {

    /**
     * 有效会话和正在进行的连接操作
     */
    private val sessions = mutableMapOf<UsbDeviceId, Session>()

    /**
     * 接收设备连接操作结果的主线程队列
     */
    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * 查询设备条目的操作状态
     *
     * @param device 目标设备
     * @param hasPermission 应用是否已获得设备访问权限
     * @return 当前操作状态
     */
    fun actionState(device: UsbDevice, hasPermission: Boolean): UsbDeviceActionState {
        val session = sessions[UsbDeviceId.from(device)]
        return when {
            session != null -> session.state
            hasPermission -> UsbDeviceActionState.READY
            else -> UsbDeviceActionState.NEEDS_PERMISSION
        }
    }

    /**
     * 获取已打开的 U 盘文件会话
     *
     * @param device 目标 USB 存储设备
     * @return 已打开的存储会话
     */
    fun drive(device: UsbDevice): UsbDrive? =
        sessions[UsbDeviceId.from(device)]?.connection as? UsbDrive

    /**
     * 在工作线程连接 USB 外设或接管 U 盘
     *
     * @param device 目标设备
     * @param hasDriveInterface 设备是否提供直接读写所需的存储接口
     * @param onComplete 主线程会话打开结果回调
     */
    fun openSession(device: UsbDevice, hasDriveInterface: Boolean, onComplete: (Result<Unit>) -> Unit) {
        val id = UsbDeviceId.from(device)
        val pending = Session(UsbDeviceActionState.OPENING, hasDriveInterface)
        sessions[id] = pending
        thread(name = "UsbDemoOpen") {
            val result = runCatching {
                if (hasDriveInterface) {
                    UsbButler.takeOverDrive(device)
                } else {
                    UsbButler.open(device)
                }
            }
            mainHandler.post {
                val connection = result.getOrNull()
                if (sessions[id] !== pending) {
                    // 设备已拔出或页面已销毁，释放刚打开的资源。
                    connection?.let(::release)
                    return@post
                }

                if (connection == null) {
                    sessions.remove(id)
                } else {
                    sessions[id] = Session(UsbDeviceActionState.ACTIVE, hasDriveInterface, connection)
                }
                onComplete(result.map { Unit })
            }
        }
    }

    /**
     * 在工作线程断开 USB 外设或释放 U 盘
     *
     * @param device 目标设备
     * @param onComplete 主线程会话释放结果回调
     */
    fun releaseSession(device: UsbDevice, onComplete: (Result<Unit>) -> Unit) {
        val id = UsbDeviceId.from(device)
        val session = sessions[id] ?: return
        releaseSession(id, session, onComplete)
    }

    /**
     * 释放页面持有的 U 盘会话
     *
     * @param onReleased 主线程会话释放结果回调
     */
    fun releaseDrives(onReleased: (Result<Unit>) -> Unit) {
        sessions.filterValues { it.isDrive && it.state != UsbDeviceActionState.RELEASING }.forEach { (id, session) ->
            if (session.state == UsbDeviceActionState.OPENING) {
                // 打开任务返回后会发现登记已移除，并自行释放结果。
                sessions.remove(id)
            } else {
                releaseSession(id, session, onReleased)
            }
        }
    }

    /**
     * 在工作线程释放会话并更新设备状态
     *
     * @param id 目标设备标识
     * @param session 待释放的会话
     * @param onComplete 主线程释放结果回调
     */
    private fun releaseSession(id: UsbDeviceId, session: Session, onComplete: (Result<Unit>) -> Unit) {
        val connection = session.connection ?: return
        val pending = Session(UsbDeviceActionState.RELEASING, session.isDrive)
        sessions[id] = pending
        release(connection) { result ->
            if (sessions[id] === pending) {
                sessions.remove(id)
                onComplete(result)
            }
        }
    }

    /**
     * 移除已拔出设备的会话
     *
     * @param device 已拔出的设备
     */
    fun detach(device: UsbDevice) {
        sessions.remove(UsbDeviceId.from(device))?.connection?.let(::release)
    }

    /**
     * 释放页面持有的设备会话
     */
    fun close() {
        val connections = sessions.values.mapNotNull { it.connection }
        sessions.clear()
        connections.forEach(::release)
    }

    /**
     * 在工作线程释放会话，避免等待正在执行的文件操作时阻塞页面
     *
     * @param connection 要释放的设备会话
     * @param onComplete 主线程关闭结果回调
     */
    private fun release(connection: Closeable, onComplete: ((Result<Unit>) -> Unit)? = null) {
        thread(name = "UsbDemoRelease") {
            val result = runCatching { connection.close() }
            if (onComplete != null) {
                mainHandler.post { onComplete(result) }
            }
        }
    }

    /**
     * 一个正在变更或已经打开的设备会话
     *
     * @property state 会话的操作状态
     * @property isDrive 是否为 U 盘会话
     * @property connection 已打开的设备连接或存储会话
     *
     * @author 杨耿雷
     * @date 2026/12/24 17:49
     */
    private class Session(
        val state: UsbDeviceActionState,
        val isDrive: Boolean,
        val connection: Closeable? = null
    )
}
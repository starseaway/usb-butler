package com.xinyi.usbbutler.transfer

import android.hardware.usb.UsbDeviceConnection
import com.xinyi.usbbutler.transfer.endpoint.UsbBulkTransfer
import com.xinyi.usbbutler.transfer.endpoint.UsbControlTransfer
import com.xinyi.usbbutler.transfer.endpoint.UsbRequestTransfer

/**
 * 当前设备连接的端点传输入口
 *
 * @param connection 传输使用的系统设备连接
 * @param defaultChunkSize 默认 Bulk 写入分块大小
 * @param checkOpen 每次传输前检查连接的回调
 *
 * @author 杨耿雷
 * @date 2026/12/23 11:18
 */
class UsbTransfer internal constructor(
    connection: UsbDeviceConnection,
    defaultChunkSize: Int,
    checkOpen: () -> Unit
) {

    /**
     * Bulk 端点的同步读写入口
     */
    val bulk = UsbBulkTransfer(connection, defaultChunkSize, checkOpen)

    /**
     * USB 控制传输入口
     */
    val control = UsbControlTransfer(connection, checkOpen)

    /**
     * 基于 [android.hardware.usb.UsbRequest] 的 Bulk 和 Interrupt 端点传输入口
     */
    val requests = UsbRequestTransfer(connection, checkOpen)
}
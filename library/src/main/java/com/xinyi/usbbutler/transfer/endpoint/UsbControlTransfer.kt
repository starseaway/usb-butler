package com.xinyi.usbbutler.transfer.endpoint

import android.hardware.usb.UsbDeviceConnection
import com.xinyi.usbbutler.error.UsbException

/**
 * USB Control Transfer 执行器
 *
 * @property connection 系统 USB 设备连接
 * @property checkConnection 传输前的连接状态检查器
 *
 * @author 杨耿雷
 * @date 2026/12/22 17:22
 */
class UsbControlTransfer internal constructor(
    private val connection: UsbDeviceConnection,
    private val checkConnection: () -> Unit
) {

    /**
     * 执行同步 Control Transfer
     *
     * @param requestType 请求类型
     * @param request 请求码
     * @param value 请求 value 字段
     * @param index 请求 index 字段
     * @param buffer 输入或输出缓冲区
     * @param length 参与传输的字节数
     * @param timeoutMillis 超时时间（毫秒）；0 使用系统默认行为
     * @return 实际传输字节数
     * @throws UsbException.TransferFailed 系统传输失败时抛出
     */
    @JvmOverloads
    @Throws(UsbException::class)
    fun transfer(
        requestType: Int,
        request: Int,
        value: Int,
        index: Int,
        buffer: ByteArray?,
        length: Int = buffer?.size ?: 0,
        timeoutMillis: Int = 0
    ): Int {
        checkConnection()

        val result = connection.controlTransfer(
            requestType,
            request,
            value,
            index,
            buffer,
            length,
            timeoutMillis
        )
        if (result < 0) {
            throw UsbException.TransferFailed("Control mTransfer failed")
        }
        return result
    }
}
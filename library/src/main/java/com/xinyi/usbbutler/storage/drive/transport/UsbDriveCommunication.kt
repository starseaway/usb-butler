package com.xinyi.usbbutler.storage.drive.transport

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import com.xinyi.usbbutler.connection.UsbConnection
import com.xinyi.usbbutler.error.UsbException
import me.jahnen.libaums.core.usb.UsbCommunication
import java.io.IOException
import java.nio.ByteBuffer

/**
 * 由 UsbButler 连接承载的 USB 大容量存储传输
 *
 * @property connection 已声明存储接口的设备连接
 * @property usbInterface 大容量存储接口
 * @property inEndpoint Bulk 输入端点
 * @property outEndpoint Bulk 输出端点
 *
 * @author 杨耿雷
 * @date 2026/12/24 17:25
 */
internal class UsbDriveCommunication(
    private val connection: UsbConnection,
    override val usbInterface: UsbInterface,
    override val inEndpoint: UsbEndpoint,
    override val outEndpoint: UsbEndpoint
) : UsbCommunication {

    /**
     * 发送命令或数据至 Bulk 输出端点
     *
     * @param src 待发送的数据
     * @return 实际发送的字节数
     */
    override fun bulkOutTransfer(src: ByteBuffer): Int = transfer {
        connection.mTransfer.bulk.write(
            outEndpoint,
            src,
            UsbCommunication.TRANSFER_TIMEOUT
        )
    }

    /**
     * 从 Bulk 输入端点读取数据或状态
     *
     * @param dest 接收缓冲区
     * @return 实际接收的字节数
     */
    override fun bulkInTransfer(dest: ByteBuffer): Int = transfer {
        connection.mTransfer.bulk.read(
            inEndpoint,
            dest,
            UsbCommunication.TRANSFER_TIMEOUT
        )
    }

    /**
     * 执行存储协议使用的 USB 控制请求
     *
     * @param requestType 请求类型
     * @param request 请求码
     * @param value 请求的值
     * @param index 请求的索引
     * @param buffer 数据缓冲区
     * @param length 数据长度
     * @return 实际传输字节数
     */
    override fun controlTransfer(
        requestType: Int,
        request: Int,
        value: Int,
        index: Int,
        buffer: ByteArray,
        length: Int
    ): Int = transfer {
        connection.mTransfer.control.transfer(
            requestType, request, value, index, buffer, length, UsbCommunication.TRANSFER_TIMEOUT
        )
    }

    /**
     * 发送 Bulk-Only Reset 请求并清除两个端点的暂停状态
     */
    override fun resetDevice() {
        controlTransfer(
            UsbConstants.USB_TYPE_CLASS or 0x01,
            0xFF, 0, usbInterface.id, ByteArray(0), 0
        )
        clearFeatureHalt(inEndpoint)
        clearFeatureHalt(outEndpoint)
    }

    /**
     * 清除指定端点的暂停状态
     *
     * @param endpoint 要恢复传输的端点
     */
    override fun clearFeatureHalt(endpoint: UsbEndpoint) {
        controlTransfer(
            0x02,
            0x01,
            0,
            endpoint.address,
            ByteArray(0),
            0
        )
    }

    /**
     * 关闭存储操作使用的设备连接
     */
    override fun close() = connection.close()

    /**
     * 将 UsbButler 传输异常转换为存储驱动使用的 I/O 异常
     *
     * @param operation 要执行的端点传输
     * @return 实际传输字节数
     */
    private inline fun transfer(operation: () -> Int): Int {
        return try {
            operation()
        } catch (error: UsbException) {
            throw IOException(error.message, error)
        }
    }
}
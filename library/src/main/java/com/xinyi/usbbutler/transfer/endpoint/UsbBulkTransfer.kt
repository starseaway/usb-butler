package com.xinyi.usbbutler.transfer.endpoint

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.os.CancellationSignal
import com.xinyi.usbbutler.callback.UsbChangeListener
import com.xinyi.usbbutler.error.UsbException
import java.nio.ByteBuffer
import java.nio.ReadOnlyBufferException
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * USB Bulk Transfer 执行器
 *
 * 读取和写入分别串行，互不阻塞。
 *
 * @property connection 系统 USB 设备连接
 * @property defaultChunkSize 默认写入分块大小
 * @property checkConnection 传输前的连接状态检查器
 *
 * @author 杨耿雷
 * @date 2026/12/22 17:09
 */
class UsbBulkTransfer internal constructor(
    private val connection: UsbDeviceConnection,
    private val defaultChunkSize: Int,
    private val checkConnection: () -> Unit
) {

    /**
     * 读取操作互斥锁
     */
    private val mReadLock = ReentrantLock()

    /**
     * 写入操作互斥锁
     */
    private val mWriteLock = ReentrantLock()

    /**
     * 同步读取 Bulk 输入端点
     *
     * @param endpoint Bulk 输入端点
     * @param buffer 接收数据的字节数组
     * @param timeoutMillis 超时时间（毫秒）
     * @return 实际读取字节数
     * @throws UsbException.TransferFailed 读取失败时抛出
     */
    @JvmOverloads
    @Throws(UsbException::class)
    fun read(endpoint: UsbEndpoint, buffer: ByteArray, timeoutMillis: Int = 0): Int =
        readBytes(endpoint, buffer, 0, buffer.size, timeoutMillis)

    /**
     * 同步读取 Bulk 输入端点至 ByteBuffer
     *
     * @param endpoint Bulk 输入端点
     * @param buffer 接收数据的 ByteBuffer
     * @param timeoutMillis 超时时间（毫秒）
     * @return 实际读取字节数
     * @throws ReadOnlyBufferException 缓冲区为只读时抛出
     */
    @JvmOverloads
    @Throws(UsbException::class)
    fun read(endpoint: UsbEndpoint, buffer: ByteBuffer, timeoutMillis: Int = 0): Int {
        if (buffer.isReadOnly) {
            throw ReadOnlyBufferException()
        }

        val position = buffer.position()
        val length = buffer.remaining()
        if (buffer.hasArray()) {
            // 切片的底层偏移可能不是零，传输从当前 position 开始。
            val offset = buffer.arrayOffset() + position
            val count = readBytes(endpoint, buffer.array(), offset, length, timeoutMillis)
            buffer.position(position + count)
            return count
        }

        val temporary = ByteArray(length)
        val count = read(endpoint, temporary, timeoutMillis)

        buffer.put(temporary, 0, count)
        return count
    }

    /**
     * 同步分块写入 Bulk 输出端点
     *
     * @param endpoint Bulk 输出端点
     * @param data 待写入字节数组
     * @param timeoutMillis 每次分块传输的超时时间（毫秒）
     * @param chunkSize 单次传输最大字节数
     * @return 完成写入的总字节数
     * @throws UsbException.TransferFailed 任一分块写入失败时抛出
     */
    @JvmOverloads
    @Throws(UsbException::class)
    fun write(
        endpoint: UsbEndpoint,
        data: ByteArray,
        timeoutMillis: Int = 0,
        chunkSize: Int = defaultChunkSize
    ): Int = writeBytes(endpoint, data, 0, data.size, timeoutMillis, chunkSize)

    /**
     * 同步写入 ByteBuffer 剩余内容
     *
     * 成功后推进原 ByteBuffer 的 position。
     *
     * @param endpoint Bulk 输出端点
     * @param buffer 待写入 ByteBuffer
     * @param timeoutMillis 每次分块传输的超时时间（毫秒）
     * @param chunkSize 单次传输最大字节数
     * @return 完成写入的总字节数
     */
    @JvmOverloads
    @Throws(UsbException::class)
    fun write(
        endpoint: UsbEndpoint,
        buffer: ByteBuffer,
        timeoutMillis: Int = 0,
        chunkSize: Int = defaultChunkSize
    ): Int {
        val position = buffer.position()
        val length = buffer.remaining()
        val count = if (buffer.hasArray()) {
            val offset = buffer.arrayOffset() + position
            writeBytes(endpoint, buffer.array(), offset, length, timeoutMillis, chunkSize)
        } else {
            val data = ByteArray(length)
            buffer.duplicate().get(data)
            writeBytes(endpoint, data, 0, length, timeoutMillis, chunkSize)
        }

        // 所有分块写完后才推进调用方缓冲区的位置。
        buffer.position(position + count)
        return count
    }

    /**
     * 在调用线程持续读取设备上报的数据
     *
     * @param endpoint Bulk 输入端点
     * @param bufferSize 单次读取缓冲区大小
     * @param timeoutMillis 单次读取超时时间（毫秒），须大于零
     * @param cancellationSignal 取消信号，当前读取返回后结束
     * @param listener 在调用线程接收实际读出的数据
     */
    @JvmOverloads
    @Throws(UsbException::class)
    fun readLoop(
        endpoint: UsbEndpoint,
        bufferSize: Int = maxOf(endpoint.maxPacketSize, defaultChunkSize),
        timeoutMillis: Int = 1_000,
        cancellationSignal: CancellationSignal,
        listener: UsbChangeListener<ByteArray>
    ) {
        require(bufferSize > 0) {
            "bufferSize must be greater than 0"
        }
        require(timeoutMillis > 0) {
            "timeoutMillis must be greater than 0"
        }
        val buffer = ByteArray(bufferSize)

        while (!cancellationSignal.isCanceled && !Thread.currentThread().isInterrupted) {
            val count = try {
                read(endpoint, buffer, timeoutMillis)
            } catch (_: UsbException.TransferFailed) {
                // Android 用相同结果表示读取超时和传输失败。
                if (Thread.currentThread().isInterrupted || cancellationSignal.isCanceled) {
                    return
                }
                try {
                    Thread.sleep(10)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return
                }
                continue
            }
            if (count > 0 && !cancellationSignal.isCanceled) {
                listener.onChanged(buffer.copyOf(count))
            }
        }
    }

    /**
     * 读取字节数组中的指定范围
     *
     * @param endpoint Bulk 输入端点
     * @param buffer 目标字节数组
     * @param offset 第一个待写入的位置
     * @param length 可写入的字节数
     * @param timeoutMillis 本次读取的超时时间（毫秒）
     * @return 实际读取字节数
     */
    private fun readBytes(
        endpoint: UsbEndpoint,
        buffer: ByteArray,
        offset: Int,
        length: Int,
        timeoutMillis: Int
    ): Int = mReadLock.withLock {
        requireInputEndpoint(endpoint)
        checkConnection()

        val count = connection.bulkTransfer(endpoint, buffer, offset, length, timeoutMillis)
        if (count < 0) {
            throw UsbException.TransferFailed("Bulk read failed at endpoint ${endpoint.address}")
        }
        count
    }

    /**
     * 分块写入字节数组中的指定范围
     *
     * 部分写入时从已完成位置继续，直到全部数据发送完成。
     *
     * @param endpoint Bulk 输出端点
     * @param data 待写入数据
     * @param offset 第一个待发送的位置
     * @param length 本次要发送的总字节数
     * @param timeoutMillis 单次分块超时时间（毫秒）
     * @param chunkSize 单次传输最大字节数
     * @return 完成写入的总字节数
     */
    private fun writeBytes(
        endpoint: UsbEndpoint,
        data: ByteArray,
        offset: Int,
        length: Int,
        timeoutMillis: Int,
        chunkSize: Int
    ): Int = mWriteLock.withLock {
        requireOutputEndpoint(endpoint)
        require(chunkSize > 0) { "chunkSize must be greater than 0" }
        checkConnection()

        var sent = 0
        while (sent < length) {
            val requested = minOf(chunkSize, length - sent)
            val written =
                connection.bulkTransfer(endpoint, data, offset + sent, requested, timeoutMillis)
            if (written <= 0) {
                throw UsbException.TransferFailed("Bulk write stopped at $sent/$length bytes")
            }
            sent += written
        }
        sent
    }

    /**
     * 校验输入端点方向
     *
     * @param endpoint 待校验端点
     */
    private fun requireInputEndpoint(endpoint: UsbEndpoint) {
        require(endpoint.direction == UsbConstants.USB_DIR_IN) {
            "endpoint must be an IN endpoint"
        }
    }

    /**
     * 校验输出端点方向
     *
     * @param endpoint 待校验端点
     */
    private fun requireOutputEndpoint(endpoint: UsbEndpoint) {
        require(endpoint.direction == UsbConstants.USB_DIR_OUT) {
            "endpoint must be an OUT endpoint"
        }
    }
}
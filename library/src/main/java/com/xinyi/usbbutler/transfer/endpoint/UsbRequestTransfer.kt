package com.xinyi.usbbutler.transfer.endpoint

import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbRequest
import android.os.Build
import android.os.CancellationSignal
import com.xinyi.usbbutler.error.UsbException
import java.nio.ByteBuffer
import java.util.concurrent.TimeoutException
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * 基于 UsbRequest 的异步传输执行器
 *
 * 同一执行器上的请求串行执行，适用于受系统支持的 Bulk 和 Interrupt 端点。
 *
 * @property connection 系统 USB 设备连接
 * @property checkConnection 传输前的连接状态检查器
 *
 * @author 杨耿雷
 * @date 2026/12/22 17:37
 */
class UsbRequestTransfer internal constructor(
    private val connection: UsbDeviceConnection,
    private val checkConnection: () -> Unit
) {

    /**
     * UsbRequest 操作互斥锁
     */
    private val mRequestLock = ReentrantLock()

    /**
     * 执行一次 UsbRequest 异步传输
     *
     * 在调用线程等待完成。Android 8.0 以下使用系统无超时的等待接口。
     *
     * @param endpoint Bulk 或 Interrupt 端点
     * @param buffer 传输缓冲区
     * @param timeoutMillis 等待完成的超时时间（毫秒）；0 表示无限等待
     * @param cancellationSignal 可取消当前请求的独立信号
     * @return 实际传输字节数
     * @throws UsbException.TransferFailed 请求初始化、排队、超时或传输失败时抛出
     */
    @JvmOverloads
    @Throws(UsbException::class)
    fun transfer(
        endpoint: UsbEndpoint,
        buffer: ByteBuffer,
        timeoutMillis: Long = 0L,
        cancellationSignal: CancellationSignal? = null
    ): Int = mRequestLock.withLock {
        checkConnection()
        cancellationSignal?.throwIfCanceled()
        executeRequest(endpoint, buffer, timeoutMillis, cancellationSignal)
    }

    /**
     * 创建、排队并等待单个 UsbRequest
     *
     * @param endpoint 目标端点
     * @param buffer 传输缓冲区
     * @param timeoutMillis 请求超时时间（毫秒）
     * @param cancellationSignal 本次请求的取消信号
     * @return 实际传输字节数
     */
    private fun executeRequest(
        endpoint: UsbEndpoint,
        buffer: ByteBuffer,
        timeoutMillis: Long,
        cancellationSignal: CancellationSignal?
    ): Int {
        val request = UsbRequest()
        if (!request.initialize(connection, endpoint)) {
            request.close()
            throw UsbException.TransferFailed("Unable to initialize UsbRequest")
        }

        return try {
            queueAndWait(request, buffer, timeoutMillis, cancellationSignal)
        } finally {
            request.close()
        }
    }

    /**
     * 将 UsbRequest 加入队列并等待完成
     *
     * @param request 已初始化的 UsbRequest
     * @param buffer 传输缓冲区
     * @param timeoutMillis 请求超时时间（毫秒）
     * @param cancellationSignal 本次请求的取消信号
     * @return 实际传输字节数
     */
    private fun queueAndWait(
        request: UsbRequest,
        buffer: ByteBuffer,
        timeoutMillis: Long,
        cancellationSignal: CancellationSignal?
    ): Int {
        val startPosition = buffer.position()
        if (!queueRequest(request, buffer)) {
            throw UsbException.TransferFailed("Unable to queue UsbRequest")
        }

        cancellationSignal?.setOnCancelListener {
            request.cancel()
        }
        return try {
            waitForRequest(request, timeoutMillis)
            cancellationSignal?.throwIfCanceled()
            buffer.position() - startPosition
        } catch (error: UsbException.TransferFailed) {
            cancellationSignal?.throwIfCanceled()
            throw error
        } finally {
            cancellationSignal?.setOnCancelListener(null)
        }
    }

    /**
     * 等待指定 UsbRequest 完成
     *
     * @param request 正在等待的 UsbRequest
     * @param timeoutMillis 请求超时时间（毫秒）
     */
    private fun waitForRequest(request: UsbRequest, timeoutMillis: Long) {
        try {
            val completed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && timeoutMillis > 0L) {
                connection.requestWait(timeoutMillis)
            } else {
                connection.requestWait()
            }
            if (completed !== request) {
                throw UsbException.TransferFailed("UsbRequest did not complete")
            }
        } catch (_: TimeoutException) {
            request.cancel()
            throw UsbException.TransferFailed("UsbRequest timed out after $timeoutMillis ms")
        }
    }

    /**
     * 根据 Android 版本将 UsbRequest 加入队列
     *
     * @param request 已初始化的 UsbRequest
     * @param buffer 传输缓冲区
     * @return true 表示成功加入请求队列
     */
    @Suppress("DEPRECATION")
    private fun queueRequest(request: UsbRequest, buffer: ByteBuffer): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            request.queue(buffer)
        } else {
            request.queue(buffer, buffer.remaining())
        }
    }
}
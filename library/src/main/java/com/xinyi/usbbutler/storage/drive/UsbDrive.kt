package com.xinyi.usbbutler.storage.drive

import android.os.CancellationSignal
import com.xinyi.usbbutler.callback.UsbChangeListener
import com.xinyi.usbbutler.connection.UsbConnection
import com.xinyi.usbbutler.error.UsbException
import com.xinyi.usbbutler.storage.drive.transport.UsbDriveVolume
import com.xinyi.usbbutler.storage.model.StorageTransferProgress
import com.xinyi.usbbutler.storage.model.UsbFileInfo
import me.jahnen.libaums.core.fs.UsbFile
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * 一次 FAT32 文件访问会话
 *
 * 会话持有 USB 存储接口。文件操作与关闭会话串行执行，关闭后释放接口。
 *
 * @property connection 独占存储接口的 USB 连接
 * @param root FAT32 分区的根目录
 *
 * @author 杨耿雷
 * @date 2026/12/24 17:33
 */
class UsbDrive private constructor(
    private val connection: UsbConnection,
    root: UsbFile
) : Closeable {

    companion object {

        /** 一次接管最多尝试获取存储接口的次数，包含首次尝试 */
        private const val MAX_TAKEOVER_ATTEMPTS = 5

        /** 本次获取接口失败后，下一次尝试前的等待时间（毫秒） */
        private const val TAKEOVER_RETRY_DELAY_MILLIS = 250L

        /**
         * 接管存储接口并打开 FAT32 会话
         *
         * @param openConnection 打开本次尝试使用的 USB 连接
         * @return 已接管的 U 盘文件访问会话
         */
        internal fun takeOver(openConnection: () -> UsbConnection): UsbDrive {
            var attemptsRemaining = MAX_TAKEOVER_ATTEMPTS
            while (true) {
                try {
                    return open(openConnection(), force = true)
                } catch (error: UsbException.StorageInterfaceBusy) {
                    // 打开失败的连接已经关闭，只有获取存储接口失败时才重试。
                    attemptsRemaining--
                    if (attemptsRemaining == 0) {
                        throw error
                    }
                }

                try {
                    Thread.sleep(TAKEOVER_RETRY_DELAY_MILLIS)
                } catch (error: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw UsbException.StorageAccess("USB drive takeover interrupted", error)
                }
            }
        }

        /**
         * 打开存储会话，并在初始化失败时释放连接
         *
         * @param connection 已打开的 USB 设备连接
         * @param force 是否允许接管内核驱动占用的存储接口
         * @return USB 存储会话
         */
        internal fun open(connection: UsbConnection, force: Boolean): UsbDrive {
            try {
                return UsbDrive(connection, UsbDriveVolume.openRoot(connection, force))
            } catch (error: Exception) {
                runCatching {
                    connection.close()
                }.onFailure(error::addSuppressed)
                if (error is UsbException) {
                    throw error
                }
                throw UsbException.StorageAccess("Unable to open USB mass storage", error)
            }
        }
    }

    /**
     * 当前分区的文件操作
     */
    private val storage = Fat32Storage(root)

    /**
     * 检查文件或目录是否存在
     *
     * @param path 相对于分区根目录的路径
     * @return 路径存在时返回 true
     */
    @Throws(UsbException::class)
    fun exists(path: String): Boolean = access(path) {
        storage.exists(path)
    }

    /**
     * 查询文件或目录信息
     *
     * @param path 相对于分区根目录的路径
     * @return 文件或目录信息，路径不存在时返回 null
     */
    @Throws(UsbException::class)
    fun find(path: String): UsbFileInfo? = access(path) {
        storage.find(path)
    }

    /**
     * 列出指定目录中的直接子项
     *
     * @param path 目录路径，默认为分区根目录
     * @return 目录中的文件和子目录，路径不存在或指向文件时返回空列表
     */
    @JvmOverloads
    @Throws(UsbException::class)
    fun list(path: String = ""): List<UsbFileInfo> = access(path) {
        storage.list(path)
    }

    /**
     * 将小文件读入内存
     *
     * @param path 文件路径
     * @param maxBytes 允许读入内存的最大字节数
     * @return 文件内容
     */
    @JvmOverloads
    @Throws(UsbException::class)
    fun read(path: String, maxBytes: Int = Int.MAX_VALUE): ByteArray = access(path) {
        storage.read(path, maxBytes)
    }

    /**
     * 将 U 盘文件分块读入输出流
     *
     * @param path 文件路径
     * @param output 接收文件内容的输出流，由调用方关闭
     * @param onProgress 分块读取进度，在调用线程回调
     */
    @JvmOverloads
    @Throws(UsbException::class)
    fun read(
        path: String,
        output: OutputStream,
        onProgress: UsbChangeListener<StorageTransferProgress>? = null
    ) = access(path) {
        storage.readTo(path, output, null, onProgress)
    }

    /**
     * 将 U 盘文件分块读入输出流，支持取消
     *
     * @param path 文件路径
     * @param output 接收文件内容的输出流，由调用方关闭并处理未完成的内容
     * @param cancellationSignal 取消信号，当前分块完成后停止传输
     * @param onProgress 在调用线程回调，输出流刷新成功后通知完成
     */
    @Throws(UsbException::class)
    fun read(
        path: String,
        output: OutputStream,
        cancellationSignal: CancellationSignal,
        onProgress: UsbChangeListener<StorageTransferProgress>? = null
    ) = access(path) {
        storage.readTo(path, output, cancellationSignal, onProgress)
    }

    /**
     * 覆盖写入相对于分区根目录的文件
     *
     * @param path 文件路径，缺失的父目录会自动创建
     * @param data 待写入字节
     * @param onProgress 在调用线程回调，文件关闭后通知完成
     */
    @JvmOverloads
    @Throws(UsbException::class)
    fun write(
        path: String,
        data: ByteArray,
        onProgress: UsbChangeListener<StorageTransferProgress>? = null
    ) {
        data.inputStream().use { input ->
            write(path, input, data.size.toLong(), onProgress)
        }
    }

    /**
     * 将字节数组分块写入 U 盘文件，支持取消
     *
     * @param path 文件路径，缺失的父目录会自动创建
     * @param data 待写入字节
     * @param cancellationSignal 取消信号，当前分块完成后停止传输
     * @param onProgress 在调用线程回调，文件关闭后通知完成
     */
    @Throws(UsbException::class)
    fun write(
        path: String,
        data: ByteArray,
        cancellationSignal: CancellationSignal,
        onProgress: UsbChangeListener<StorageTransferProgress>? = null
    ) {
        data.inputStream().use { input ->
            write(path, input, data.size.toLong(), cancellationSignal, onProgress)
        }
    }

    /**
     * 将输入流分块写入 U 盘文件
     *
     * @param path 文件路径，缺失的父目录会自动创建
     * @param input 从当前位置开始读取的输入流，由调用方关闭
     * @param totalBytes 要写入的字节数
     * @param onProgress 在调用线程回调，文件关闭后通知完成
     */
    @JvmOverloads
    @Throws(UsbException::class)
    fun write(
        path: String,
        input: InputStream,
        totalBytes: Long,
        onProgress: UsbChangeListener<StorageTransferProgress>? = null
    ) = access(path) {
        storage.writeFrom(path, input, totalBytes, null, onProgress)
    }

    /**
     * 将输入流分块写入 U 盘文件，支持取消
     *
     * 取消或失败时会尝试删除本次新建的文件。覆盖已有文件时可能保留部分写入的内容。
     *
     * @param path 文件路径，缺失的父目录会自动创建
     * @param input 从当前位置开始读取的输入流，由调用方关闭
     * @param totalBytes 要写入的字节数，范围为 0 到 FAT32 单文件大小上限
     * @param cancellationSignal 取消信号，当前分块完成后停止传输
     * @param onProgress 在调用线程回调，文件关闭后通知完成
     */
    @Throws(UsbException::class)
    fun write(
        path: String,
        input: InputStream,
        totalBytes: Long,
        cancellationSignal: CancellationSignal,
        onProgress: UsbChangeListener<StorageTransferProgress>? = null
    ) = access(path) {
        storage.writeFrom(path, input, totalBytes, cancellationSignal, onProgress)
    }

    /**
     * 关闭会话并释放 USB 存储接口
     */
    @Synchronized
    override fun close() = connection.close()

    /**
     * 在有效会话中执行文件操作并统一 I/O 异常
     *
     * @param path 用于定位文件错误的路径
     * @param operation 文件操作
     * @return 文件操作结果
     */
    @Synchronized
    private fun <T> access(path: String, operation: () -> T): T {
        if (!connection.isOpen) {
            throw UsbException.Disconnected(connection.mDeviceId)
        }

        return try {
            operation()
        } catch (error: IOException) {
            throw UsbException.StorageAccess("Unable to access USB drive file: $path", error)
        }
    }
}

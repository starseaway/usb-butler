package com.xinyi.usbbutler.storage.drive

import com.xinyi.usbbutler.connection.UsbConnection
import com.xinyi.usbbutler.error.UsbException
import com.xinyi.usbbutler.storage.drive.transport.UsbDriveVolume
import me.jahnen.libaums.core.fs.UsbFile
import me.jahnen.libaums.core.fs.UsbFileInputStream
import me.jahnen.libaums.core.fs.UsbFileOutputStream
import java.io.Closeable
import java.io.IOException

/**
 * 一次 FAT32 文件访问会话
 *
 * 会话持有 USB 存储接口。文件操作与关闭会话串行执行，关闭后释放接口。
 *
 * @property connection 独占存储接口的 USB 连接
 * @property root FAT32 分区的根目录
 *
 * @author 杨耿雷
 * @date 2026/12/24 17:33
 */
class UsbDrive private constructor(
    private val connection: UsbConnection,
    private val root: UsbFile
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
     * 读取相对于分区根目录的文件
     *
     * @param path 文件路径
     * @param maxBytes 允许读入内存的最大字节数
     * @return 文件内容
     */
    @JvmOverloads
    @Synchronized
    @Throws(UsbException::class)
    fun read(path: String, maxBytes: Int = Int.MAX_VALUE): ByteArray {
        require(maxBytes >= 0) {
            "maxBytes must not be negative"
        }
        val parts = pathParts(path)
        return access(path) {
            val file = root.search(parts.joinToString("/"))
                ?: throw UsbException.StorageAccess("File does not exist: $path")
            if (file.isDirectory || file.length > maxBytes) {
                throw UsbException.StorageAccess("Path is not a file or exceeds the read limit: $path")
            }
            UsbFileInputStream(file).use { it.readBytes() }
        }
    }

    /**
     * 覆盖写入相对于分区根目录的文件
     *
     * @param path 文件路径，缺失的父目录会自动创建
     * @param data 待写入字节
     */
    @Synchronized
    @Throws(UsbException::class)
    fun write(path: String, data: ByteArray) {
        val parts = pathParts(path)
        access(path) {
            var directory = root
            for (name in parts.dropLast(1)) {
                val child = directory.search(name) ?: directory.createDirectory(name)
                if (!child.isDirectory) {
                    throw UsbException.StorageAccess("Path component is not a directory: $name")
                }
                directory = child
            }

            val name = parts.last()
            val file = directory.search(name) ?: directory.createFile(name)
            if (file.isDirectory) {
                throw UsbException.StorageAccess("Path is a directory: $path")
            }
            UsbFileOutputStream(file).use {
                file.length = data.size.toLong()
                if (data.isNotEmpty()) {
                    it.write(data)
                }
            }
        }
    }

    /**
     * 关闭会话并释放 USB 存储接口
     */
    @Synchronized
    override fun close() = connection.close()

    /**
     * 校验并拆分根目录相对路径
     *
     * @param path 文件路径
     * @return 文件路径片段
     */
    private fun pathParts(path: String): List<String> {
        val parts = path.split('/').filter(String::isNotEmpty)
        require(parts.isNotEmpty() && parts.none {
            it.isBlank() || it == "." || it == ".." || '\\' in it
        }) {
            "A valid drive-relative file path is required"
        }
        return parts
    }

    /**
     * 在有效会话中执行文件操作并统一 I/O 异常
     *
     * @param path 用于定位文件错误的路径
     * @param operation 文件操作
     * @return 文件操作结果
     */
    private inline fun <T> access(path: String, operation: () -> T): T {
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
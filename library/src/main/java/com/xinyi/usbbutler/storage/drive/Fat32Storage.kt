package com.xinyi.usbbutler.storage.drive

import android.os.CancellationSignal
import com.xinyi.usbbutler.callback.UsbChangeListener
import com.xinyi.usbbutler.error.UsbException
import com.xinyi.usbbutler.storage.model.StorageTransferProgress
import com.xinyi.usbbutler.storage.model.UsbFileInfo
import me.jahnen.libaums.core.fs.UsbFile
import me.jahnen.libaums.core.fs.UsbFileInputStream
import me.jahnen.libaums.core.fs.UsbFileOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * FAT32 分区的文件查询和分块读写
 *
 * @property root 分区根目录
 *
 * @author 杨耿雷
 * @date 2026/12/30 13:52
 */
internal class Fat32Storage(private val root: UsbFile) {

    companion object {

        /** 文件读写分块大小，单位字节 */
        private const val CHUNK_SIZE = 64 * 1024

        /** FAT32 单个文件允许的最大字节数 */
        private const val MAX_FILE_SIZE = 0xFFFF_FFFFL
    }

    /**
     * 检查指定路径是否存在
     *
     * @param path 文件或目录路径
     * @return 找到对应节点时返回 true
     */
    fun exists(path: String): Boolean = resolve(path) != null

    /**
     * 查询文件或目录信息
     *
     * @param path 相对于分区根目录的路径
     * @return 文件或目录信息，路径不存在时返回 null
     */
    fun find(path: String): UsbFileInfo? {
        return resolve(path)?.toInfo()
    }

    /**
     * 列出指定目录中的直接子项
     *
     * @param path 目录路径，空字符串表示分区根目录
     * @return 目录中的文件和子目录，路径不存在或指向文件时返回空列表
     */
    fun list(path: String): List<UsbFileInfo> {
        val directory = resolve(path)
        if (directory == null || !directory.isDirectory) {
            return emptyList()
        }

        return directory.listFiles().map { it.toInfo() }
    }

    /**
     * 将小文件读入内存
     *
     * @param path 文件路径
     * @param maxBytes 允许读入内存的最大字节数
     * @return 文件内容
     */
    fun read(path: String, maxBytes: Int): ByteArray {
        require(maxBytes >= 0) {
            "maxBytes must not be negative"
        }

        val file = requireFile(path)
        if (file.length > maxBytes) {
            throw UsbException.StorageAccess("File exceeds the read limit: $path")
        }

        return UsbFileInputStream(file).use { it.readBytes() }
    }

    /**
     * 读取指定文件并刷新目标输出流
     *
     * @param path 文件路径
     * @param output 接收文件内容的输出流
     * @param cancellationSignal 取消信号
     * @param onProgress 分块传输进度
     */
    fun readTo(
        path: String,
        output: OutputStream,
        cancellationSignal: CancellationSignal?,
        onProgress: UsbChangeListener<StorageTransferProgress>?
    ) {
        cancellationSignal?.throwIfCanceled()

        val file = requireFile(path)
        val totalBytes = file.length
        UsbFileInputStream(file).use { input ->
            copyChunks(input, output, totalBytes, cancellationSignal, onProgress)
        }

        // 调用方可能传入缓冲流，最后一块写入失败时不能报告完成。
        output.flush()
        onProgress?.onChanged(StorageTransferProgress(totalBytes, totalBytes))
    }

    /**
     * 将指定长度的数据写入目标文件
     *
     * @param path 文件路径
     * @param input 文件内容输入流
     * @param totalBytes 待写入的字节数
     * @param cancellationSignal 取消信号
     * @param onProgress 分块传输进度
     */
    fun writeFrom(
        path: String,
        input: InputStream,
        totalBytes: Long,
        cancellationSignal: CancellationSignal?,
        onProgress: UsbChangeListener<StorageTransferProgress>?
    ) {
        require(totalBytes in 0L..MAX_FILE_SIZE) {
            "File size is outside the FAT32 limit: $totalBytes"
        }
        cancellationSignal?.throwIfCanceled()

        val parts = pathParts(path)
        val directory = ensureDirectory(parts.dropLast(1))
        val name = parts.last()
        val existingFile = directory.search(name)
        if (existingFile?.isDirectory == true) {
            throw UsbException.StorageAccess("Path is a directory: $path")
        }

        // 查找父目录期间可能已取消，在覆盖同名文件前再确认一次。
        cancellationSignal?.throwIfCanceled()
        val file = existingFile ?: directory.createFile(name)
        try {
            UsbFileOutputStream(file).use { output ->
                file.length = totalBytes
                copyChunks(input, output, totalBytes, cancellationSignal, onProgress)
            }
        } catch (error: Exception) {
            if (existingFile == null) {
                runCatching { file.delete() }.onFailure(error::addSuppressed)
            }
            throw error
        }

        // 关闭输出流会刷盘，成功后才通知调用方文件已写完。
        onProgress?.onChanged(StorageTransferProgress(totalBytes, totalBytes))
    }

    /**
     * 分块复制指定长度的内容，完成进度由调用方在文件操作成功后通知
     *
     * @param input 源输入流
     * @param output 目标输出流
     * @param totalBytes 本次复制的总字节数
     * @param cancellationSignal 取消信号
     * @param onProgress 分块传输进度
     */
    private fun copyChunks(
        input: InputStream,
        output: OutputStream,
        totalBytes: Long,
        cancellationSignal: CancellationSignal?,
        onProgress: UsbChangeListener<StorageTransferProgress>?
    ) {
        val buffer = ByteArray(minOf(CHUNK_SIZE.toLong(), totalBytes).toInt())
        var copied = 0L

        while (copied < totalBytes) {
            cancellationSignal?.throwIfCanceled()

            // 只消费约定长度，保留输入流中后续的数据。
            val remaining = minOf(buffer.size.toLong(), totalBytes - copied).toInt()
            val count = input.read(buffer, 0, remaining)
            if (count < 0) {
                throw EOFException("Expected $totalBytes bytes, received $copied")
            }
            if (count == 0) {
                throw IOException("Input stream did not return any data")
            }

            output.write(buffer, 0, count)
            copied += count
            if (copied < totalBytes) {
                onProgress?.onChanged(StorageTransferProgress(copied, totalBytes))
            }
        }

        cancellationSignal?.throwIfCanceled()
    }

    /**
     * 按路径逐级查找文件或目录
     *
     * @param path 相对于分区根目录的路径
     * @return 目标节点，路径不存在时返回 null
     */
    private fun resolve(path: String): UsbFile? {
        if (path.trim('/').isEmpty()) {
            return root
        }

        var current = root
        for (name in pathParts(path)) {
            if (!current.isDirectory) {
                return null
            }
            current = current.search(name) ?: return null
        }
        return current
    }

    /**
     * 获取待读取的文件
     *
     * @param path 文件路径
     * @return 文件节点
     */
    private fun requireFile(path: String): UsbFile {
        val file = resolve(path) ?: throw UsbException.StorageAccess("File does not exist: $path")
        if (file.isDirectory) {
            throw UsbException.StorageAccess("Path is a directory: $path")
        }
        return file
    }

    /**
     * 获取目标目录并补齐缺失的父目录
     *
     * @param names 从根目录开始的各级目录名
     * @return 最后一级目录
     */
    private fun ensureDirectory(names: List<String>): UsbFile {
        var directory = root
        for (name in names) {
            val child = directory.search(name) ?: directory.createDirectory(name)
            if (!child.isDirectory) {
                throw UsbException.StorageAccess("Path component is not a directory: $name")
            }
            directory = child
        }
        return directory
    }

    /**
     * 提取关闭会话后仍可使用的文件信息
     *
     * @return 文件或目录信息
     */
    private fun UsbFile.toInfo(): UsbFileInfo {
        // FAT32 目录没有文件长度，根目录也没有记录修改时间的目录项。
        return UsbFileInfo(
            name = name,
            path = absolutePath,
            size = if (isDirectory) 0L else length,
            isDirectory = isDirectory,
            lastModified = if (isRoot) 0L else lastModified()
        )
    }

    /**
     * 校验并拆分根目录相对路径
     *
     * @param path 文件路径
     * @return 文件路径片段
     */
    private fun pathParts(path: String): List<String> {
        val parts = path.split('/').filter(String::isNotEmpty)
        val invalid = parts.any {
            it.isBlank() || it == "." || it == ".." || '\\' in it
        }
        require(parts.isNotEmpty() && !invalid) {
            "A valid drive-relative file path is required"
        }
        return parts
    }
}
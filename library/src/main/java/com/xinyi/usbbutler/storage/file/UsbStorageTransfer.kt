package com.xinyi.usbbutler.storage.file

import android.content.ContentResolver
import android.net.Uri
import android.os.CancellationSignal
import androidx.documentfile.provider.DocumentFile
import com.xinyi.usbbutler.callback.UsbChangeListener
import com.xinyi.usbbutler.error.UsbException
import com.xinyi.usbbutler.storage.model.StorageTransferProgress

/**
 * 文档树文件传输执行器
 *
 * 在调用线程处理文件导入、导出、复制、移动和进度通知。
 *
 * @property resolver Android 内容解析器
 * @property tree 目标文档树
 *
 * @author 杨耿雷
 * @date 2026/12/24 11:09
 */
class UsbStorageTransfer internal constructor(
    private val resolver: ContentResolver,
    private val tree: UsbStorageTree
) {

    /**
     * 从外部 URI 导入文件
     *
     * 取消信号会在下一次分块复制前停止任务。
     *
     * @param source 源文件 URI
     * @param destinationPath 文档树中的目标相对路径
     * @param totalBytes 已知的源文件总字节数
     * @param onProgress 分块复制进度回调
     * @param cancellationSignal 可选的取消信号
     * @throws UsbException.StorageAccess 源或目标无法打开时抛出
     */
    @JvmOverloads
    @Throws(UsbException.StorageAccess::class, java.io.IOException::class)
    fun copyFrom(
        source: Uri,
        destinationPath: String,
        totalBytes: Long? = null,
        onProgress: UsbChangeListener<StorageTransferProgress>? = null,
        cancellationSignal: CancellationSignal? = null
    ) {
        cancellationSignal?.throwIfCanceled()
        val destination = tree.createFile(destinationPath)
        resolver.openInputStream(source)?.use { input ->
            resolver.openOutputStream(destination.uri, "rwt")?.use { output ->
                copyStream(input, output, totalBytes, onProgress, cancellationSignal)
            } ?: throw UsbException.StorageAccess("Unable to open destination: $destinationPath")
        } ?: throw UsbException.StorageAccess("Unable to open source: $source")
    }

    /**
     * 将文档树文件导出至外部 URI
     *
     * @param sourcePath 文档树中的源文件相对路径
     * @param destination 目标文件 URI
     * @param onProgress 分块复制进度回调
     * @param cancellationSignal 可选的取消信号
     * @throws UsbException.StorageAccess 源或目标无法打开时抛出
     */
    @JvmOverloads
    @Throws(UsbException.StorageAccess::class, java.io.IOException::class)
    fun copyTo(
        sourcePath: String,
        destination: Uri,
        onProgress: UsbChangeListener<StorageTransferProgress>? = null,
        cancellationSignal: CancellationSignal? = null
    ) {
        cancellationSignal?.throwIfCanceled()
        val source = tree.requireFile(sourcePath)
        resolver.openInputStream(source.uri)?.use { input ->
            resolver.openOutputStream(destination, "rwt")?.use { output ->
                copyStream(
                    input,
                    output,
                    source.length().takeIf { it >= 0L },
                    onProgress,
                    cancellationSignal
                )
            } ?: throw UsbException.StorageAccess("Unable to open destination: $destination")
        } ?: throw UsbException.StorageAccess("Unable to open source: $sourcePath")
    }

    /**
     * 在文档树中复制或移动文件与目录
     *
     * 目录会递归复制全部子项。
     *
     * @param sourcePath 源文件或目录相对路径
     * @param destinationPath 目标文件或目录相对路径
     * @param move true 表示复制完成后删除源项
     * @param cancellationSignal 可选的取消信号
     * @throws UsbException.StorageAccess 复制失败或移动后无法删除源项时抛出
     */
    @JvmOverloads
    @Throws(UsbException.StorageAccess::class, java.io.IOException::class)
    fun copy(
        sourcePath: String,
        destinationPath: String,
        move: Boolean = false,
        cancellationSignal: CancellationSignal? = null
    ) {
        cancellationSignal?.throwIfCanceled()
        val source = tree.resolve(sourcePath)
            ?: throw UsbException.StorageAccess("Path does not exist: $sourcePath")
        val isDirectory = source.isDirectory
        validateCopyPaths(sourcePath, destinationPath, isDirectory)

        if (isDirectory) {
            val destination = tree.createDirectory(destinationPath)
            copyDirectory(source, destination, cancellationSignal)
        } else {
            val destination =
                tree.createFile(destinationPath, source.type ?: "application/octet-stream")
            copyFile(source, destination, cancellationSignal)
        }
        cancellationSignal?.throwIfCanceled()
        if (move && !source.delete()) {
            throw UsbException.StorageAccess("Copied but could not remove source: $sourcePath")
        }
    }

    /**
     * 校验复制操作的源路径与目标路径
     *
     * 禁止覆盖源项自身，也禁止把目录复制到自身子目录，否则可能截断文件或产生无限递归。
     *
     * @param sourcePath 源相对路径
     * @param destinationPath 目标相对路径
     * @param sourceIsDirectory 源项是否为目录
     * @throws IllegalArgumentException 路径关系不允许复制时抛出
     */
    private fun validateCopyPaths(
        sourcePath: String,
        destinationPath: String,
        sourceIsDirectory: Boolean
    ) {
        val normalizedSource = normalizePath(sourcePath)
        val normalizedDestination = normalizePath(destinationPath)

        require(normalizedSource.isNotEmpty()) {
            "The authorized root directory cannot be copied"
        }
        require(normalizedDestination.isNotEmpty()) {
            "destinationPath must not be blank"
        }
        require(normalizedSource != normalizedDestination) {
            "sourcePath and destinationPath must be different"
        }
        require(!sourceIsDirectory || !normalizedDestination.startsWith("$normalizedSource/")) {
            "A directory cannot be copied into its own descendant"
        }
    }

    /**
     * 递归复制目录节点
     *
     * @param source 源目录节点
     * @param destination 已定位的目标目录
     * @param cancellationSignal 可选的取消信号
     */
    private fun copyDirectory(
        source: DocumentFile,
        destination: DocumentFile,
        cancellationSignal: CancellationSignal?
    ) {
        require(source.uri != destination.uri) {
            "Source and destination directories must be different"
        }
        cancellationSignal?.throwIfCanceled()

        for (child in source.listFiles()) {
            cancellationSignal?.throwIfCanceled()
            val name = child.name ?: "unnamed"
            require(name.isNotBlank() && '/' !in name && name != "." && name != "..") {
                "Invalid child document name: $name"
            }

            // 从当前目标目录定位子项，递归时沿用已解析的文档。
            if (child.isDirectory) {
                val childDirectory = tree.ensureChildDirectory(destination, name)
                copyDirectory(child, childDirectory, cancellationSignal)
            } else {
                val childFile = tree.ensureChildFile(
                    destination,
                    name,
                    child.type ?: "application/octet-stream"
                )
                copyFile(child, childFile, cancellationSignal)
            }
        }
    }

    /**
     * 复制单个文件节点
     *
     * @param source 源文件节点
     * @param destination 已定位的目标文件
     * @param cancellationSignal 可选的取消信号
     */
    private fun copyFile(
        source: DocumentFile,
        destination: DocumentFile,
        cancellationSignal: CancellationSignal?
    ) {
        require(source.uri != destination.uri) {
            "Source and destination files must be different"
        }
        cancellationSignal?.throwIfCanceled()

        resolver.openInputStream(source.uri)?.use { input ->
            resolver.openOutputStream(destination.uri, "rwt")?.use { output ->
                copyStream(input, output, null, null, cancellationSignal)
            } ?: throw UsbException.StorageAccess("Unable to open destination: ${destination.uri}")
        } ?: throw UsbException.StorageAccess("Unable to open source: ${source.uri}")
    }

    /**
     * 支持取消和进度通知的分块流复制
     *
     * @param input 输入流
     * @param output 输出流
     * @param totalBytes 已知总字节数
     * @param onProgress 分块复制进度回调
     * @param cancellationSignal 可选的取消信号
     */
    private fun copyStream(
        input: java.io.InputStream,
        output: java.io.OutputStream,
        totalBytes: Long?,
        onProgress: UsbChangeListener<StorageTransferProgress>?,
        cancellationSignal: CancellationSignal?
    ) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var copied = 0L

        while (true) {
            cancellationSignal?.throwIfCanceled()
            val count = input.read(buffer)
            if (count < 0) {
                break
            }

            output.write(buffer, 0, count)
            copied += count
            onProgress?.onChanged(StorageTransferProgress(copied, totalBytes))
        }
    }

    /**
     * 标准化相对路径
     *
     * @param path 原始相对路径
     * @return 使用斜杠连接的路径片段
     */
    private fun normalizePath(path: String): String {
        return path.split('/')
            .filter(String::isNotBlank)
            .joinToString("/")
    }
}
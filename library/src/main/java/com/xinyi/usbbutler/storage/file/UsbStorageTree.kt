package com.xinyi.usbbutler.storage.file

import android.content.ContentResolver
import androidx.documentfile.provider.DocumentFile
import com.xinyi.usbbutler.error.UsbException

/**
 * 用户已授权目录中的文件操作，所有路径均相对于授权根目录
 *
 * @property resolver Android 内容解析器
 * @property root 用户授权的文档树根目录
 *
 * @author 杨耿雷
 * @date 2026/12/24 10:47
 */
class UsbStorageTree internal constructor(
    private val resolver: ContentResolver,
    val root: DocumentFile
) {

    /**
     * 当前文档树的大文件传输入口
     */
    val transfer = UsbStorageTransfer(
        resolver = resolver,
        tree = this
    )

    /**
     * 列出指定目录中的直接子项
     *
     * @param path 相对于授权根目录的目录路径；空字符串表示根目录
     * @return 目录子项；路径不存在时返回空列表
     */
    @JvmOverloads
    fun list(path: String = ""): List<DocumentFile> = resolve(path)?.listFiles()?.toList().orEmpty()

    /**
     * 查找指定相对路径
     *
     * @param path 相对于授权根目录的路径
     * @return 对应文档；路径不存在时为 null
     */
    fun find(path: String): DocumentFile? = resolve(path)

    /**
     * 创建目录及缺失的父目录
     *
     * @param path 相对于授权根目录的目录路径
     * @return 已存在或新建的目录
     */
    @Throws(UsbException.StorageAccess::class)
    fun createDirectory(path: String): DocumentFile {
        val parts = segments(path)
        require(parts.isNotEmpty()) {
            "path must not be blank"
        }
        return ensureDirectories(parts)
    }

    /**
     * 创建文件及缺失的父目录
     *
     * @param path 相对于授权根目录的文件路径
     * @param mimeType 文件 MIME 类型
     * @return 已存在或新建的文件
     * @throws UsbException.StorageAccess 文件无法创建时抛出
     */
    @JvmOverloads
    @Throws(UsbException.StorageAccess::class)
    fun createFile(path: String, mimeType: String = "application/octet-stream"): DocumentFile {
        val parts = segments(path)
        require(parts.isNotEmpty()) {
            "path must contain a file name"
        }
        val parent = ensureDirectories(parts.dropLast(1))
        return ensureChildFile(parent, parts.last(), mimeType)
    }

    /**
     * 删除指定文件或目录
     *
     * @param path 相对于授权根目录的路径
     * @return true 表示系统删除成功
     */
    fun delete(path: String): Boolean = resolve(path)?.delete() ?: false

    /**
     * 重命名指定文件或目录
     *
     * @param path 相对于授权根目录的原路径
     * @param newName 不包含路径分隔符的新名称
     * @return true 表示系统重命名成功
     */
    fun rename(path: String, newName: String): Boolean {
        require(newName.isNotBlank() && '/' !in newName) {
            "newName must be a single non-blank name"
        }
        return resolve(path)?.renameTo(newName) ?: false
    }

    /**
     * 将文件完整读取为字节数组
     *
     * 大文件应使用流式导出接口，避免占用过多内存。
     *
     * @param path 相对于授权根目录的文件路径
     * @return 文件完整内容
     * @throws UsbException.StorageAccess 文件不存在或无法打开时抛出
     */
    @Throws(UsbException.StorageAccess::class, java.io.IOException::class)
    fun read(path: String): ByteArray {
        val file = requireFile(path)
        return resolver.openInputStream(file.uri)?.use { it.readBytes() }
            ?: throw UsbException.StorageAccess("Unable to open file for reading: $path")
    }

    /**
     * 写入或追加文件内容
     *
     * @param path 相对于授权根目录的文件路径
     * @param data 待写入字节数组
     * @param append true 表示追加；false 表示覆盖
     * @param mimeType 新建文件时使用的 MIME 类型
     * @throws UsbException.StorageAccess 文件无法创建或打开时抛出
     */
    @JvmOverloads
    @Throws(UsbException.StorageAccess::class, java.io.IOException::class)
    fun write(
        path: String,
        data: ByteArray,
        append: Boolean = false,
        mimeType: String = "application/octet-stream"
    ) {
        val file = resolve(path) ?: createFile(path, mimeType)
        resolver.openOutputStream(file.uri, if (append) "wa" else "rwt")?.use { outputStream ->
            outputStream.write(data)
        } ?: throw UsbException.StorageAccess("Unable to open file for writing: $path")
    }

    /**
     * 解析相对于授权根目录的路径
     *
     * @param path 相对路径
     * @return 对应文档；路径不存在时为 null
     */
    internal fun resolve(path: String): DocumentFile? {
        var current = root
        for (segment in segments(path)) {
            current = current.findFile(segment) ?: return null
        }
        return current
    }

    /**
     * 获取或创建父目录下的一个子目录
     *
     * @param parent 目标父目录
     * @param name 子目录名称
     * @return 已存在或新建的子目录
     * @throws UsbException.StorageAccess 同名项不是目录或无法创建时抛出
     */
    internal fun ensureChildDirectory(parent: DocumentFile, name: String): DocumentFile {
        val existing = parent.findFile(name)
            ?: return parent.createDirectory(name)
                ?: throw UsbException.StorageAccess("Unable to create directory: $name")
        if (!existing.isDirectory) {
            throw UsbException.StorageAccess("Path segment is not a directory: $name")
        }

        return existing
    }

    /**
     * 获取或创建父目录下的一个文件
     *
     * @param parent 目标父目录
     * @param name 文件名
     * @param mimeType 新建文件的 MIME 类型
     * @return 已存在或新建的文件
     * @throws UsbException.StorageAccess 同名项不是文件或无法创建时抛出
     */
    internal fun ensureChildFile(
        parent: DocumentFile,
        name: String,
        mimeType: String
    ): DocumentFile {
        val existing = parent.findFile(name)
            ?: return parent.createFile(mimeType, name)
            ?: throw UsbException.StorageAccess("Unable to create file: $name")
        if (!existing.isFile) {
            throw UsbException.StorageAccess("Path is not a file: $name")
        }

        return existing
    }

    /**
     * 依次确认并创建目录片段
     *
     * @param parts 目录名称片段
     * @return 最后一层目录
     * @throws UsbException.StorageAccess 路径片段是文件或目录创建失败时抛出
     */
    private fun ensureDirectories(parts: List<String>): DocumentFile {
        var current = root
        for (name in parts) {
            current = ensureChildDirectory(current, name)
        }
        return current
    }

    /**
     * 获取存在的文件文档
     *
     * @param path 文件相对路径
     * @return 对应文件文档
     * @throws UsbException.StorageAccess 路径不存在或不是文件时抛出
     */
    internal fun requireFile(path: String): DocumentFile {
        val value = resolve(path) ?: throw UsbException.StorageAccess("File does not exist: $path")
        if (!value.isFile) throw UsbException.StorageAccess("Path is not a file: $path")
        return value
    }

    /**
     * 校验并拆分相对路径
     *
     * @param path 待拆分相对路径
     * @return 已移除空段的路径片段
     * @throws IllegalArgumentException 路径包含相对遍历片段时抛出
     */
    private fun segments(path: String): List<String> {
        return path.split('/').filter(String::isNotBlank).also {
            require(it.none { part -> part == "." || part == ".." }) {
                "Relative path traversal is not allowed"
            }
        }
    }
}
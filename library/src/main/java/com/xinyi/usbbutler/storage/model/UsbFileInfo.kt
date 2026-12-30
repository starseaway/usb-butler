package com.xinyi.usbbutler.storage.model

/**
 * FAT32 分区中的文件或目录信息
 *
 * @property name 文件名或目录名，根目录为 /
 * @property path 从分区根目录开始的完整路径，可直接用于后续查询和读写
 * @property size 文件大小，单位字节，目录为 0
 * @property isDirectory 是否为目录
 * @property lastModified 最后修改时间，单位为自 Unix 纪元起的毫秒数，根目录为 0
 *
 * @author 杨耿雷
 * @date 2026/12/30 13:45
 */
data class UsbFileInfo(
    val name: String,
    val path: String,
    val size: Long,
    val isDirectory: Boolean,
    val lastModified: Long
)
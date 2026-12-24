package com.xinyi.usbbutler.storage.model

import android.os.Environment
import java.io.File

/**
 * Android 系统可见的可移除存储卷快照
 *
 * @property uuid 系统存储卷 UUID；系统未提供时为 null
 * @property description 面向用户的存储卷描述
 * @property state 当前挂载状态
 * @property isRemovable 是否为可移除存储
 * @property directory 系统允许访问时的卷目录；不可用时为 null
 * @property totalBytes 可获取时的总容量字节数
 * @property freeBytes 可获取时的剩余容量字节数
 *
 * @author 杨耿雷
 * @date 2026/12/23 09:07
 */
data class UsbStorageVolume(
    val uuid: String?,
    val description: String,
    val state: String,
    val isRemovable: Boolean,
    val directory: File?,
    val totalBytes: Long?,
    val freeBytes: Long?
) {
    /**
     * 存储卷是否处于已挂载状态
     */
    val isMounted: Boolean get() = state == Environment.MEDIA_MOUNTED || state == Environment.MEDIA_MOUNTED_READ_ONLY

    /**
     * 存储卷是否以只读方式挂载
     */
    val isReadOnly: Boolean get() = state == Environment.MEDIA_MOUNTED_READ_ONLY
}
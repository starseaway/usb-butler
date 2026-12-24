package com.xinyi.usbbutler.storage.model

/**
 * 存储文件传输进度
 *
 * @property bytesCopied 已完成传输的字节数
 * @property totalBytes 已知的总字节数；未知时为 null
 *
 * @author 杨耿雷
 * @date 2026/12/23 09:17
 */
data class StorageTransferProgress(val bytesCopied: Long, val totalBytes: Long?)
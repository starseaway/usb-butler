package com.xinyi.usbbutler.storage

import android.content.BroadcastReceiver
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.net.Uri
import android.os.Build
import android.os.storage.StorageManager
import androidx.documentfile.provider.DocumentFile
import com.xinyi.usbbutler.callback.UsbChangeListener
import com.xinyi.usbbutler.callback.UsbStatePublisher
import com.xinyi.usbbutler.device.model.interfaces
import com.xinyi.usbbutler.error.UsbException
import com.xinyi.usbbutler.storage.file.UsbStorageTree
import com.xinyi.usbbutler.storage.model.UsbStorageVolume
import java.io.Closeable
import java.io.File

/**
 * 系统存储卷监听及 Storage Access Framework 文件访问入口
 *
 * 普通应用不能主动挂载或卸载卷，也不能保证获得真实文件路径；文件操作必须使用用户授权的树 [Uri]。
 *
 * @property context 应用上下文
 *
 * @author 杨耿雷
 * @date 2026/12/23 09:29
 */
class UsbStorageManager internal constructor(private val context: Context) : Closeable {

    companion object {

        /**
         * 检查设备或其接口是否声明为 USB Mass Storage
         *
         * @param device 目标 USB 设备
         * @return true 表示设备包含 Mass Storage 类别
         */
        internal fun isMassStorageDevice(device: UsbDevice): Boolean {
            val isUsbClassMassStorage = device.deviceClass == UsbConstants.USB_CLASS_MASS_STORAGE
            val hasMassStorageInterface = device.interfaces.any { usbInterface ->
                usbInterface.interfaceClass == UsbConstants.USB_CLASS_MASS_STORAGE
            }
            return isUsbClassMassStorage || hasMassStorageInterface
        }
    }

    /**
     * 系统存储管理器
     */
    private val mStorageManager = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager

    /**
     * 可移除存储卷快照及变化回调
     */
    private val mVolumeState = UsbStatePublisher<List<UsbStorageVolume>>(emptyList())

    /**
     * 存储卷广播接收器是否已经注册
     */
    private var isRegistered = false

    /**
     * 当前可移除存储卷快照
     */
    val volumes: List<UsbStorageVolume>
        get() = mVolumeState.value

    /**
     * 观察当前存储卷及后续挂载变化
     *
     * @param listener 主线程存储卷回调
     * @return 可关闭的订阅
     */
    fun observeVolumes(listener: UsbChangeListener<List<UsbStorageVolume>>): Closeable =
        mVolumeState.subscribe(listener)

    /**
     * 存储卷状态广播接收器
     */
    private val mReceiver = object : BroadcastReceiver() {

        /**
         * 收到存储卷变化后刷新卷列表
         *
         * @param context 广播上下文
         * @param intent 存储卷状态广播
         */
        override fun onReceive(context: Context, intent: Intent) = refresh()
    }

    /**
     * 启动存储卷状态监听
     *
     * 重复调用不会重复注册广播。
     */
    @Synchronized
    fun start() {
        if (isRegistered) {
            return
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_EJECT)
            addAction(Intent.ACTION_MEDIA_REMOVED)
            addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
            addDataScheme(ContentResolver.SCHEME_FILE)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(mReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            context.registerReceiver(mReceiver, filter)
        }
        isRegistered = true
        refresh()
    }

    /**
     * 停止存储卷状态监听
     */
    @Synchronized
    fun stop() {
        if (!isRegistered) {
            return
        }

        runCatching { context.unregisterReceiver(mReceiver) }
        isRegistered = false
    }

    /**
     * 刷新系统可见的可移除存储卷列表
     *
     * Android 7.0 以下无法通过公共 API 枚举 StorageVolume，返回空列表。
     */
    fun refresh() {
        val currentVolumes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            mStorageManager.storageVolumes.map { volume ->
                val directory = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) volume.directory else null
                UsbStorageVolume(
                    uuid = volume.uuid,
                    description = volume.getDescription(context),
                    state = volume.state,
                    isRemovable = volume.isRemovable,
                    directory = directory,
                    totalBytes = directory?.takeIf(File::canRead)?.totalSpace,
                    freeBytes = directory?.takeIf(File::canRead)?.freeSpace
                )
            }.filter(UsbStorageVolume::isRemovable)
        } else {
            emptyList()
        }
        mVolumeState.update(currentVolumes)
    }

    /**
     * 保存文档树长期访问授权
     *
     * @param uri ACTION_OPEN_DOCUMENT_TREE 返回的树 URI
     * @param write 是否同时保存写入授权
     * @return 已打开的文档树访问对象
     * @throws UsbException.StorageAccess 系统拒绝保存授权时抛出
     */
    @JvmOverloads
    @Throws(UsbException.StorageAccess::class)
    fun persistTreePermission(uri: Uri, write: Boolean = true): UsbStorageTree {
        var flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
        if (write) {
            flags = flags or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        }

        try {
            context.contentResolver.takePersistableUriPermission(uri, flags)
        } catch (error: SecurityException) {
            throw UsbException.StorageAccess("Unable to persist storage permission", error)
        }
        return openTree(uri)
    }

    /**
     * 打开已经授权的文档树
     *
     * @param uri 文档树 URI
     * @return 文档树访问对象
     * @throws UsbException.StorageAccess URI 无法解析为文档树时抛出
     */
    @Throws(UsbException.StorageAccess::class)
    fun openTree(uri: Uri): UsbStorageTree {
        val root = DocumentFile.fromTreeUri(context, uri)
            ?: throw UsbException.StorageAccess("Invalid document tree URI: $uri")
        return UsbStorageTree(context.contentResolver, root)
    }

    /**
     * 关闭存储卷监听器
     */
    override fun close() = stop()
}
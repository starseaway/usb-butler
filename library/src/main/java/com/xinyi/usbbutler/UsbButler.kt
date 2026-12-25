package com.xinyi.usbbutler

import android.app.Application
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import com.xinyi.usbbutler.callback.UsbChangeListener
import com.xinyi.usbbutler.config.UsbButlerConfig
import com.xinyi.usbbutler.connection.UsbConnection
import com.xinyi.usbbutler.device.UsbDevices
import com.xinyi.usbbutler.device.filter.UsbDeviceFilter
import com.xinyi.usbbutler.device.model.UsbDeviceId
import com.xinyi.usbbutler.device.model.UsbDeviceInfo
import com.xinyi.usbbutler.error.UsbException
import com.xinyi.usbbutler.monitor.UsbDeviceMonitor
import com.xinyi.usbbutler.monitor.listener.UsbDeviceChangeListener
import com.xinyi.usbbutler.permission.UsbPermission
import com.xinyi.usbbutler.permission.UsbPermissionListener
import com.xinyi.usbbutler.storage.UsbStorageManager
import com.xinyi.usbbutler.storage.drive.UsbDrive
import com.xinyi.usbbutler.storage.drive.transport.UsbDriveVolume

/**
 * USB 设备查询、监听、权限、连接和存储的统一入口
 *
 * @author 杨耿雷
 * @date 2026/12/23 10:47
 */
object UsbButler {

    /**
     * 应用进程的 Application
     */
    private lateinit var mApplication: Application

    /**
     * 全局配置
     */
    private var mConfig: UsbButlerConfig = UsbButlerConfig.defaultConfig()

    /**
     * 获取系统 USB 服务
     */
    private val mUsbManager by lazy {
        mApplication.getSystemService(Application.USB_SERVICE) as UsbManager
    }

    /**
     * USB 权限申请和结果回调
     */
    private val mPermission = lazy { UsbPermission(mApplication, mUsbManager) }

    /**
     * USB 设备监控器
     */
    private val mDeviceMonitor = lazy {
        UsbDeviceMonitor(
            context = mApplication,
            usbManager = mUsbManager,
            deviceFilter = mConfig.deviceFilter
        )
    }

    /**
     * USB
     */
    private val mStorage by lazy {
        UsbStorageManager(mApplication)
    }

    /**
     * 创建初始化配置构建器
     *
     * @return UsbButler 配置构建器
     */
    @JvmStatic
    fun builder(): UsbButlerConfig.Builder = UsbButlerConfig.Builder()

    /**
     * 使用默认配置初始化 UsbButler
     *
     * @param application Application 实例
     */
    @JvmStatic
    fun init(application: Application) = init(application, mConfig)

    /**
     * 使用指定配置初始化 UsbButler
     *
     * 首次调用保存应用与配置。各组件在首次使用时创建。
     *
     * @param application Application 实例
     * @param config 初始化配置
     */
    @JvmStatic
    fun init(application: Application, config: UsbButlerConfig) {
        if (isInitialized()) {
            return
        }

        mConfig = config
        mApplication = application
    }

    /**
     * 判断 UsbButler 是否已经初始化
     *
     * @return true 表示已保存全局配置
     */
    @JvmStatic
    fun isInitialized(): Boolean = ::mApplication.isInitialized

    /**
     * 检查系统是否支持 USB Host
     *
     * @return true 表示系统声明支持 USB Host
     */
    @JvmStatic
    fun isUsbHostSupported(): Boolean {
        checkInitialized()
        return UsbDevices.isHostSupported(mApplication)
    }

    /**
     * 注册 USB 设备变更监听
     *
     * 先通知当前设备列表，后续仅在符合过滤条件的设备发生变化时通知。
     * 同一监听器实例重复注册时保留首次注册的过滤条件。
     * 可从任意线程调用，注册在主线程执行。
     *
     * @param filter 在全局规则上附加的设备过滤条件
     * @param listener 主线程设备列表及插拔变化回调
     * @throws IllegalStateException 尚未初始化时抛出
     * @throws UsbException.HostNotSupported 系统不支持 USB Host 时抛出
     */
    @JvmStatic
    @JvmOverloads
    @Throws(UsbException.HostNotSupported::class)
    fun registerDeviceChangeListener(
        filter: UsbDeviceFilter = UsbDeviceFilter.ALL,
        listener: UsbDeviceChangeListener
    ) = registerDeviceChangeListener(filter, listener, null)

    /**
     * 注册 USB 设备变更监听并接收监听错误
     *
     * @param filter 在全局规则上附加的设备过滤条件
     * @param listener 主线程设备列表及插拔变化回调
     * @param onError 在主线程接收注册或刷新失败的回调
     * @throws IllegalStateException 尚未初始化时抛出
     * @throws UsbException.HostNotSupported 系统不支持 USB Host 时抛出
     */
    @JvmStatic
    @JvmOverloads
    @Throws(UsbException.HostNotSupported::class)
    fun registerDeviceChangeListener(
        filter: UsbDeviceFilter = UsbDeviceFilter.ALL,
        listener: UsbDeviceChangeListener,
        onError: UsbChangeListener<Exception>?
    ) {
        if (!isUsbHostSupported()) {
            throw UsbException.HostNotSupported()
        }

        mDeviceMonitor.value.registerDeviceChangeListener(filter, listener, onError)
    }

    /**
     * 注销 USB 设备变更监听
     *
     * 最后一个监听器注销时注销系统广播。
     *
     * @param listener 注册时传入的监听器实例
     */
    @JvmStatic
    fun unregisterDeviceChangeListener(listener: UsbDeviceChangeListener) {
        if (mDeviceMonitor.isInitialized()) {
            mDeviceMonitor.value.unregisterDeviceChangeListener(listener)
        }
    }

    /**
     * 获取符合全局过滤规则的当前设备列表
     *
     * @return 当前设备列表快照
     */
    @JvmStatic
    fun devices(): List<UsbDevice> = findDevices()

    /**
     * 查询当前符合条件的 USB 设备
     *
     * @param filter 在全局规则上附加的设备过滤条件
     * @return 符合条件的设备列表
     */
    @JvmStatic
    @JvmOverloads
    fun findDevices(filter: UsbDeviceFilter = UsbDeviceFilter.ALL): List<UsbDevice> {
        checkInitialized()

        return UsbDevices.find(mUsbManager, mConfig.deviceFilter, filter)
    }

    /**
     * 刷新已注册监听器的设备列表
     */
    @JvmStatic
    fun refreshDevices() {
        checkInitialized()
        if (mDeviceMonitor.isInitialized()) {
            mDeviceMonitor.value.refresh()
        }
    }

    /**
     * 判断指定设备是否仍然接入
     *
     * @param device 目标 USB 设备
     * @return true 表示设备仍存在于系统设备列表
     */
    @JvmStatic
    fun isAttached(device: UsbDevice): Boolean {
        checkInitialized()

        return UsbDevices.isAttached(mUsbManager, UsbDeviceId.from(device))
    }

    /**
     * 检查指定设备访问权限
     *
     * @param device 目标 USB 设备
     * @return true 表示已经获得访问权限
     */
    @JvmStatic
    fun hasPermission(device: UsbDevice): Boolean {
        checkInitialized()
        return UsbPermission.hasPermission(mUsbManager, device)
    }

    /**
     * 申请指定设备访问权限
     *
     * 对同一设备等待中的申请，同一个监听器实例接收一次结果。
     *
     * @param device 目标 USB 设备
     * @param listener 主线程授权结果回调
     */
    @JvmStatic
    fun requestPermission(device: UsbDevice, listener: UsbPermissionListener) {
        checkInitialized()
        mPermission.value.request(device, listener)
    }

    /**
     * 注销 USB 权限监听器
     *
     * 注销后，该监听器不再接收此前申请的授权回调。
     *
     * @param listener 申请时传入的监听器实例
     */
    @JvmStatic
    fun unregisterPermissionListener(listener: UsbPermissionListener) {
        if (mPermission.isInitialized()) {
            mPermission.value.unregisterPermissionListener(listener)
        }
    }

    /**
     * 打开指定 USB 设备连接
     *
     * - 每次调用独立向系统打开连接。
     * - 调用方持有返回对象，并在用完或设备拔出时关闭。
     *
     * @param device 目标 USB 设备
     * @return 打开的设备连接
     * @throws UsbException.DeviceNotFound 设备已经拔出时抛出
     * @throws UsbException.PermissionDenied 尚未获得权限时抛出
     * @throws UsbException.ConnectionFailed 系统无法打开设备时抛出
     */
    @JvmStatic
    @Throws(UsbException::class)
    fun open(device: UsbDevice): UsbConnection {
        checkInitialized()
        return UsbConnection.open(mUsbManager, device, mConfig.transferChunkSize)
    }

    /**
     * 打开 USB 存储设备的 FAT32 文件访问会话
     *
     * 使用首个可用的 FAT32 分区。应在工作线程调用，用完关闭会话以释放接口。
     *
     * @param device 已授权的 USB 存储设备
     * @param force 是否按 [takeOverDrive] 的方式接管存储接口
     * @return USB 文件访问会话
     * @throws UsbException 打开设备、取得存储接口或初始化文件系统失败时抛出
     */
    @JvmStatic
    @JvmOverloads
    @Throws(UsbException::class)
    fun openDrive(device: UsbDevice, force: Boolean = false): UsbDrive {
        return if (force) takeOverDrive(device) else UsbDrive.open(open(device), force = false)
    }

    /**
     * 接管指定 U 盘并打开 FAT32 文件访问会话
     *
     * 只有取得存储接口失败时才会短暂重试。接管允许断开内核存储驱动，应先停止系统对该盘的读写。
     * 在工作线程调用，用完关闭会话以释放接口。
     *
     * @param device 已授权的 USB 存储设备
     * @return 已接管的 U 盘文件访问会话
     * @throws UsbException 打开设备、接管接口或初始化 FAT32 分区失败时抛出
     */
    @JvmStatic
    @Throws(UsbException::class)
    fun takeOverDrive(device: UsbDevice): UsbDrive = UsbDrive.takeOver { open(device) }

    /**
     * 获取 USB 设备描述快照
     *
     * @param device 目标 USB 设备
     * @return 设备描述快照
     */
    @JvmStatic
    fun getDeviceInfo(device: UsbDevice): UsbDeviceInfo = UsbDevices.describe(device)

    /**
     * 判断设备是否包含 Mass Storage 类别
     *
     * @param device 目标 USB 设备
     * @return true 表示设备或其接口声明为 Mass Storage 类别
     */
    @JvmStatic
    fun isMassStorageDevice(device: UsbDevice): Boolean = UsbStorageManager.isMassStorageDevice(device)

    /**
     * 检查设备是否提供直接读写所需的 USB 存储接口
     *
     * 仅检查接口描述。FAT32 分区在打开存储会话时识别。
     *
     * @param device 目标 USB 设备
     * @return 是否存在带 Bulk IN 和 Bulk OUT 端点的 SCSI Bulk-Only 存储接口
     */
    @JvmStatic
    fun hasDriveInterface(device: UsbDevice): Boolean = UsbDriveVolume.hasDriveInterface(device)

    /**
     * 获取存储卷与 SAF 文件管理器
     *
     * 存储卷监听由调用方通过 [UsbStorageManager.start] 启动。
     *
     * @return 当前配置下的存储管理器
     */
    @JvmStatic
    fun storage(): UsbStorageManager {
        checkInitialized()
        return mStorage
    }

    /**
     * 在执行操作前检查 UsbButler 是否已初始化
     *
     * @throws IllegalStateException 尚未初始化时抛出
     */
    private fun checkInitialized() {
        check(isInitialized()) {
            "UsbButler.init(application) must be called first"
        }
    }
}
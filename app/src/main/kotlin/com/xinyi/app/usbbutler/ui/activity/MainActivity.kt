package com.xinyi.app.usbbutler.ui.activity

import android.hardware.usb.UsbDevice
import android.os.Bundle
import android.view.View
import androidx.core.content.ContextCompat
import com.gyf.immersionbar.ImmersionBar
import com.xinyi.androidbasic.base.activity.BaseViewBindingActivity
import com.xinyi.app.usbbutler.R
import com.xinyi.app.usbbutler.connection.UsbDeviceActionState
import com.xinyi.app.usbbutler.connection.UsbDeviceSessions
import com.xinyi.app.usbbutler.databinding.ActivityMainBinding
import com.xinyi.app.usbbutler.ui.adapter.UsbDeviceAdapter
import com.xinyi.app.usbbutler.ui.adapter.UsbDeviceModel
import com.xinyi.app.usbbutler.ui.dialog.UsbDriveSampleDialog
import com.xinyi.device.app.AppManager
import com.xinyi.usbbutler.UsbButler
import com.xinyi.usbbutler.error.UsbException
import com.xinyi.usbbutler.models.UsbResult
import com.xinyi.usbbutler.monitor.event.UsbDeviceEvent
import com.xinyi.usbbutler.monitor.listener.UsbDeviceChangeListener
import com.xinyi.usbbutler.permission.UsbPermissionListener

/**
 * UsbButler 示例应用主界面
 *
 * @author 杨耿雷
 * @date 2026/12/23 11:42
 */
class MainActivity : BaseViewBindingActivity<ActivityMainBinding>(),
    UsbDeviceChangeListener, UsbPermissionListener {

    /**
     * USB 设备列表适配器
     */
    private val mDeviceAdapter = UsbDeviceAdapter(::handleDeviceAction, ::showDriveSample)

    /**
     * 当前显示的 U 盘文件读写弹窗
     */
    private var mDriveDialog: UsbDriveSampleDialog? = null

    /**
     * 当前页面的 USB 连接与存储会话
     */
    private val mSessions = UsbDeviceSessions()

    /**
     * 返回示例页面布局
     */
    override fun initLayoutId(): Int = R.layout.activity_main

    /**
     * 将设备快照转换成当前页面的展示状态
     *
     * @param devices 要展示的设备列表
     */
    private fun updateDeviceList(devices: List<UsbDevice> = UsbButler.devices()) {
        val items = devices.map { device ->
            val hasPermission = UsbButler.hasPermission(device)
            UsbDeviceModel(
                device = device,
                hasPermission = hasPermission,
                actionState = mSessions.actionState(device, hasPermission),
                hasDriveInterface = UsbButler.hasDriveInterface(device)
            )
        }
        renderDevices(items)
    }

    /**
     * 打开指定设备的文件读写弹窗
     *
     * @param device 设备条目对应的 USB 存储设备
     */
    private fun showDriveSample(device: UsbDevice) {
        if (mDriveDialog != null) {
            return
        }

        val drive = mSessions.drive(device) ?: return
        if (!UsbButler.isAttached(device) || !UsbButler.hasPermission(device)) {
            updateDeviceList()
            return
        }

        val dialog = UsbDriveSampleDialog(this, drive)
        dialog.setOnDismissListener { mDriveDialog = null }
        mDriveDialog = dialog
        dialog.show()
    }

    /**
     * 初始化状态栏和设备列表视图
     *
     * @param savedInstanceState 系统保存的页面状态
     */
    override fun initParams(savedInstanceState: Bundle?) {
        // 配置状态栏和标题栏占位
        ImmersionBar.with(this)
            .autoDarkModeEnable(true, 0.2f)
            .fitsSystemWindows(false)
            .init()
        ImmersionBar.setTitleBar(this, binding.llToolBar)

        // 初始化应用版本和 USB Host 能力提示
        binding.tvAppVersion.text = getString(
            R.string.version_format,
            AppManager.getAppVersionName()
        )
        val hostSupported = UsbButler.isUsbHostSupported()
        binding.tvHostStatus.text = if (hostSupported) {
            getString(R.string.host_supported)
        } else {
            getString(R.string.host_unsupported)
        }
        binding.btnRefresh.isEnabled = hostSupported

        // 初始化 USB 设备列表视图
        binding.rvDevices.apply {
            adapter = mDeviceAdapter
            itemAnimator = null
            setHasFixedSize(true)
        }
    }

    /**
     * 注册页面交互监听器
     */
    override fun initListeners() {
        if (!UsbButler.isUsbHostSupported()) {
            renderDevices(emptyList())
            return
        }
        UsbButler.registerDeviceChangeListener(listener = this, onError = ::onDeviceListError)

        binding.btnRefresh.setOnClickListener {
            UsbButler.refreshDevices()
            updateDeviceList()
            showOperationResult(getString(R.string.refresh_done), false)
        }
    }

    override fun onDevicesChanged(devices: List<UsbDevice>, events: List<UsbDeviceEvent>) {
        events.forEach { event ->
            if (event is UsbDeviceEvent.Detached) {
                dismissDriveDialog(event.device)
                mSessions.detach(event.device)
            }
        }
        updateDeviceList(devices)
    }

    /**
     * 显示设备监听或刷新失败的原因
     *
     * @param error 设备列表操作异常
     */
    private fun onDeviceListError(error: Exception) {
        val reason = error.message ?: error.javaClass.simpleName
        showOperationResult(getString(R.string.device_list_failed, reason), true)
    }

    /**
     * 渲染设备列表、空状态和设备数量
     *
     * @param devices 最新设备展示模型列表
     */
    private fun renderDevices(devices: List<UsbDeviceModel>) {
        mDeviceAdapter.submitList(devices)
        binding.tvDeviceCount.text = getString(R.string.device_count, devices.size)
        binding.emptyState.visibility = if (devices.isEmpty()) View.VISIBLE else View.GONE
        binding.rvDevices.visibility = if (devices.isEmpty()) View.GONE else View.VISIBLE
    }

    /**
     * 根据当前设备状态申请权限、打开或释放会话
     *
     * @param item 用户选择的设备展示模型
     */
    private fun handleDeviceAction(item: UsbDeviceModel) {
        val device = item.device
        // 列表差异异步提交，点击前确认按钮展示的状态仍然有效
        val currentState = mSessions.actionState(device, UsbButler.hasPermission(device))
        if (item.actionState != currentState) {
            return
        }

        when (currentState) {
            UsbDeviceActionState.NEEDS_PERMISSION -> UsbButler.requestPermission(device, this)
            UsbDeviceActionState.READY -> openSession(device, item.hasDriveInterface)
            UsbDeviceActionState.ACTIVE -> releaseSession(device, item.hasDriveInterface)
            UsbDeviceActionState.OPENING, UsbDeviceActionState.RELEASING -> Unit
        }
    }

    /**
     * 刷新页面状态并显示权限申请结果
     *
     * @param device 本次申请对应的 USB 设备
     * @param result 授权结果
     */
    override fun onPermissionResult(device: UsbDevice, result: UsbResult<UsbDevice>) {
        updateDeviceList()
        when (result) {
            is UsbResult.Success -> {
                showOperationResult(getString(R.string.permission_granted), false)
            }
            is UsbResult.Failure -> {
                val reason = result.error.message ?: result.error.javaClass.simpleName
                showOperationResult(
                    getString(R.string.permission_failed, reason),
                    true
                )
            }
        }
    }

    /**
     * 接管已授权的 U 盘或连接其他 USB 设备
     *
     * @param device 目标 USB 设备
     * @param hasDriveInterface 设备是否提供直接读写所需的存储接口
     */
    private fun openSession(device: UsbDevice, hasDriveInterface: Boolean) {
        val pending = if (hasDriveInterface) {
            getString(R.string.drive_taking_over)
        } else {
            getString(R.string.connecting_to, device.deviceName)
        }
        showOperationResult(pending, false)

        mSessions.openSession(device, hasDriveInterface) { result ->
            updateDeviceList()
            result.fold(
                onSuccess = {
                    val message = if (hasDriveInterface) {
                        getString(R.string.drive_taken_over)
                    } else {
                        getString(R.string.connected_to, device.deviceName)
                    }
                    showOperationResult(message, false)
                },
                onFailure = { error -> showOpenError(error, hasDriveInterface) }
            )
        }
        updateDeviceList()
    }

    /**
     * 释放 U 盘或断开其他 USB 设备
     *
     * @param device 目标 USB 设备
     * @param hasDriveInterface 设备是否提供直接读写所需的存储接口
     */
    private fun releaseSession(device: UsbDevice, hasDriveInterface: Boolean) {
        dismissDriveDialog(device)
        mSessions.releaseSession(device) { result ->
            updateDeviceList()
            result.fold(
                onSuccess = {
                    val message = if (hasDriveInterface) {
                        getString(R.string.drive_released)
                    } else {
                        getString(R.string.disconnected_from, device.deviceName)
                    }
                    showOperationResult(message, false)
                },
                onFailure = { error ->
                    val reason = error.message ?: error.javaClass.simpleName
                    val failed = if (hasDriveInterface) R.string.drive_release_failed else R.string.disconnect_failed
                    showOperationResult(getString(failed, reason), true)
                }
            )
        }
        updateDeviceList()
    }

    /**
     * 关闭使用该设备存储会话的弹窗
     *
     * @param device 将断开或已经拔出的设备
     */
    private fun dismissDriveDialog(device: UsbDevice) {
        val dialog = mDriveDialog ?: return
        if (dialog.drive === mSessions.drive(device)) {
            dialog.dismiss()
        }
    }

    /**
     * 显示 U 盘接管或 USB 设备连接失败的原因
     *
     * @param error 会话打开异常
     * @param hasDriveInterface 设备是否提供直接读写所需的存储接口
     */
    private fun showOpenError(error: Throwable, hasDriveInterface: Boolean) {
        val message = if (error is UsbException.StorageInterfaceBusy) {
            getString(R.string.drive_interface_busy)
        } else {
            val reason = error.message ?: error.javaClass.simpleName
            val failed = if (hasDriveInterface) R.string.drive_takeover_failed else R.string.connection_failed
            getString(failed, reason)
        }
        showOperationResult(message, true)
    }

    /**
     * 显示最近一次操作结果
     *
     * @param message 操作结果文案
     * @param isError 是否为错误结果
     */
    private fun showOperationResult(message: String, isError: Boolean) {
        binding.tvOperationResult.visibility = View.VISIBLE
        binding.tvOperationResult.text = message
        binding.tvOperationResult.setTextColor(
            ContextCompat.getColor(
                this, if (isError) {
                    R.color.error_color
                } else {
                    R.color.action_color
                }
            )
        )
    }

    /**
     * 页面退到后台时关闭读写弹窗并释放 U 盘
     */
    override fun onStop() {
        mDriveDialog?.dismiss()
        mSessions.releaseDrives {
            updateDeviceList()
        }
        if (UsbButler.isUsbHostSupported()) {
            updateDeviceList()
        }
        super.onStop()
    }

    override fun onDestroy() {
        UsbButler.unregisterDeviceChangeListener(this)
        UsbButler.unregisterPermissionListener(this)

        mSessions.close()
        super.onDestroy()
    }
}

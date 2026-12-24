package com.xinyi.app.usbbutler.ui.activity

import android.hardware.usb.UsbDevice
import android.os.Bundle
import android.view.View
import androidx.core.content.ContextCompat
import com.gyf.immersionbar.ImmersionBar
import com.xinyi.androidbasic.base.activity.BaseViewBindingActivity
import com.xinyi.app.usbbutler.R
import com.xinyi.app.usbbutler.databinding.ActivityMainBinding
import com.xinyi.app.usbbutler.ui.adapter.UsbDeviceActionState
import com.xinyi.app.usbbutler.ui.adapter.UsbDeviceAdapter
import com.xinyi.app.usbbutler.ui.adapter.UsbDeviceModel
import com.xinyi.device.app.AppManager
import com.xinyi.usbbutler.UsbButler
import com.xinyi.usbbutler.connection.UsbConnection
import com.xinyi.usbbutler.device.model.UsbDeviceId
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
    private val mDeviceAdapter = UsbDeviceAdapter(::handleDeviceAction)

    /**
     * 按 USB 设备标识索引的已打开连接
     */
    private val mOpenConnections = mutableMapOf<UsbDeviceId, UsbConnection>()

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
            val deviceId = UsbDeviceId.from(device)
            val hasPermission = UsbButler.hasPermission(device)
            UsbDeviceModel(
                device = device,
                hasPermission = hasPermission,
                actionState = resolveActionState(
                    isConnected = deviceId in mOpenConnections,
                    hasPermission = hasPermission
                )
            )
        }
        renderDevices(items)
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
                mOpenConnections.remove(UsbDeviceId.from(event.device))?.close()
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
     * 根据当前设备状态执行授权、连接或断开操作
     *
     * @param item 用户选择的设备展示模型
     */
    private fun handleDeviceAction(item: UsbDeviceModel) {
        val device = item.device
        val deviceId = UsbDeviceId.from(device)
        // 列表差异异步提交，点击前确认按钮展示的状态仍然有效
        val currentState = resolveActionState(
            isConnected = deviceId in mOpenConnections,
            hasPermission = UsbButler.hasPermission(device)
        )
        if (item.actionState != currentState) {
            return
        }

        when (currentState) {
            UsbDeviceActionState.NEEDS_PERMISSION -> UsbButler.requestPermission(device, this)
            UsbDeviceActionState.READY -> openConnection(device)
            UsbDeviceActionState.CONNECTED -> closeConnection(device)
        }
    }

    /**
     * 根据访问权限和活动连接确定按钮状态
     *
     * @param isConnected 设备是否存在活动连接
     * @param hasPermission 是否已经获得 USB 访问权限
     * @return 当前连接操作状态
     */
    private fun resolveActionState(
        isConnected: Boolean,
        hasPermission: Boolean
    ): UsbDeviceActionState {
        return when {
            isConnected -> UsbDeviceActionState.CONNECTED
            hasPermission -> UsbDeviceActionState.READY
            else -> UsbDeviceActionState.NEEDS_PERMISSION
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
     * 打开已授权设备的连接
     *
     * @param device 需要打开的 USB 设备
     */
    private fun openConnection(device: UsbDevice) {
        showOperationResult(
            getString(R.string.connecting_to, device.deviceName),
            false
        )

        try {
            val connection = UsbButler.open(device)
            mOpenConnections[connection.mDeviceId] = connection
            updateDeviceList()
            showOperationResult(
                getString(R.string.connected_to, device.deviceName),
                false
            )
        } catch (error: Exception) {
            val reason = error.message ?: error.javaClass.simpleName
            showOperationResult(
                getString(R.string.connection_failed, reason),
                true
            )
        }
    }

    /**
     * 关闭指定设备的活动连接
     *
     * @param device 需要断开连接的 USB 设备
     */
    private fun closeConnection(device: UsbDevice) {
        mOpenConnections.remove(UsbDeviceId.from(device))?.close()
        updateDeviceList()
        showOperationResult(
            getString(
                R.string.disconnected_from,
                device.deviceName
            ), false
        )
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

    override fun onDestroy() {
        UsbButler.unregisterDeviceChangeListener(this)
        UsbButler.unregisterPermissionListener(this)

        mOpenConnections.values.forEach(UsbConnection::close)
        mOpenConnections.clear()
        super.onDestroy()
    }
}
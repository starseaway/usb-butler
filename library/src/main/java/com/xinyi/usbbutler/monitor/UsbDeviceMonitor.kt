package com.xinyi.usbbutler.monitor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.xinyi.usbbutler.callback.UsbChangeListener
import com.xinyi.usbbutler.device.UsbDevices
import com.xinyi.usbbutler.device.filter.UsbDeviceFilter
import com.xinyi.usbbutler.device.model.UsbDeviceId
import com.xinyi.usbbutler.monitor.event.UsbDeviceEvent
import com.xinyi.usbbutler.monitor.listener.UsbDeviceChangeListener
import java.util.Collections
import java.util.IdentityHashMap

/**
 * 监听 USB 插拔并分发过滤后的设备列表及变化
 *
 * @property context 应用上下文
 * @property usbManager 系统 USB 服务
 * @property deviceFilter 全局设备过滤规则
 *
 * @author 杨耿雷
 * @date 2026/12/23 10:06
 */
internal class UsbDeviceMonitor(
    private val context: Context,
    private val usbManager: UsbManager,
    private val deviceFilter: UsbDeviceFilter
) {

    /**
     * 主线程 Handler
     */
    private val mMainHandler = Handler(Looper.getMainLooper())

    /**
     * 以监听器实例为键保存有效的设备监听注册
     */
    private val mRegistrations = IdentityHashMap<UsbDeviceChangeListener, Registration>()

    /**
     * 上次读取的全局设备快照
     */
    private var mKnownDevices = emptyMap<UsbDeviceId, UsbDevice>()

    /**
     * USB 插拔广播接收器
     */
    private val mReceiver = object : BroadcastReceiver() {

        /**
         * 收到 USB 插拔广播时刷新设备列表
         *
         * @param context 广播上下文
         * @param intent 已注册的 USB 插拔广播
         */
        override fun onReceive(context: Context, intent: Intent) {
            refreshOnMain()
        }
    }

    /**
     * 将设备监听注册提交到主线程
     *
     * @param filter 本次监听附加的设备过滤规则
     * @param listener 主线程设备变化回调
     * @param onError 主线程监听错误回调
     */
    fun registerDeviceChangeListener(
        filter: UsbDeviceFilter,
        listener: UsbDeviceChangeListener,
        onError: UsbChangeListener<Exception>?
    ) {
        val registration = Registration(filter, listener, onError)
        val task = Runnable {
            registerOnMain(registration)
        }
        mMainHandler.postAtTime(task, listener, SystemClock.uptimeMillis())
    }

    /**
     * 注册设备变化回调并投递初始列表
     *
     * @param registration 本次监听注册
     */
    private fun registerOnMain(registration: Registration) {
        if (registration.listener in mRegistrations) {
            return
        }

        var receiverStarted = false
        try {
            if (mRegistrations.isEmpty()) {
                registerReceiver()
                receiverStarted = true
            }

            // 先同步已有监听者，再为新监听者投递当前快照。
            reconcile()
            postChange(registration, snapshot(registration.filter), emptyList())
            mRegistrations[registration.listener] = registration
        } catch (error: Exception) {
            if (receiverStarted) {
                mKnownDevices = emptyMap()
                runCatching {
                    context.unregisterReceiver(mReceiver)
                }.onFailure(error::addSuppressed)
            }
            registration.onError?.onChanged(error)
        }
    }

    /**
     * 主动检查设备列表是否发生变化
     */
    fun refresh() {
        mMainHandler.post { refreshOnMain() }
    }

    /**
     * 在主线程更新当前设备快照
     */
    private fun refreshOnMain() {
        if (mRegistrations.isEmpty()) {
            return
        }

        try {
            reconcile()
        } catch (error: Exception) {
            mRegistrations.values.toList().forEach { registration ->
                postForRegistration(registration) { registration.onError?.onChanged(error) }
            }
        }
    }

    /**
     * 注册系统 USB 插拔广播
     */
    private fun registerReceiver() {
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(mReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(mReceiver, filter)
        }
    }

    /**
     * 取消一次监听
     *
     * > 最后一个注册取消时注销系统广播
     *
     * @param listener 注册时传入的监听器实例
     */
    fun unregisterDeviceChangeListener(listener: UsbDeviceChangeListener) {
        mMainHandler.removeCallbacksAndMessages(listener)
        if (Looper.myLooper() == mMainHandler.looper) {
            unregisterOnMain(listener)
        } else {
            mMainHandler.post { unregisterOnMain(listener) }
        }
    }

    /**
     * 在主线程移除设备监听并按需注销系统广播
     *
     * @param listener 注册时传入的监听器实例
     */
    private fun unregisterOnMain(listener: UsbDeviceChangeListener) {
        if (mRegistrations.remove(listener) != null && mRegistrations.isEmpty()) {
            mKnownDevices = emptyMap()
            context.unregisterReceiver(mReceiver)
        }
    }

    /**
     * 对比前后快照并分发当前设备列表及插拔事件
     */
    private fun reconcile() {
        val previous = mKnownDevices
        val current = UsbDevices.find(usbManager, deviceFilter)
            .associateBy(UsbDeviceId::from)
        mKnownDevices = current

        if (mRegistrations.isEmpty() || previous.keys == current.keys) {
            return
        }

        val events = buildList {
            previous.forEach { (id, device) ->
                if (id !in current) {
                    add(UsbDeviceEvent.Detached(device))
                }
            }
            current.forEach { (id, device) ->
                if (id !in previous) {
                    add(UsbDeviceEvent.Attached(device))
                }
            }
        }

        mRegistrations.values.forEach { registration ->
            val changes = events.filter { event ->
                registration.filter.matches(event.device)
            }
            if (changes.isNotEmpty()) {
                postChange(registration, snapshot(registration.filter), changes)
            }
        }
    }

    /**
     * 获取符合本次监听条件的只读快照
     *
     * @param filter 本次监听的设备过滤规则
     * @return 当前设备快照
     */
    private fun snapshot(filter: UsbDeviceFilter): List<UsbDevice> =
        Collections.unmodifiableList(mKnownDevices.values.filter(filter::matches))

    /**
     * 将一批设备变化排到主线程，注销后丢弃尚未交付的数据
     *
     * @param registration 接收变化的监听注册
     * @param devices 当前设备列表快照
     * @param events 本批插拔事件
     */
    private fun postChange(
        registration: Registration,
        devices: List<UsbDevice>,
        events: List<UsbDeviceEvent>
    ) {
        postForRegistration(registration) {
            registration.listener.onDevicesChanged(devices, Collections.unmodifiableList(events))
        }
    }

    /**
     * 排队交付当前注册对应的回调
     *
     * @param registration 接收回调的监听注册
     * @param callback 待交付的回调
     */
    private fun postForRegistration(registration: Registration, callback: () -> Unit) {
        val task = Runnable {
            // 同一个监听器重新注册后，忽略上一次注册留下的回调。
            if (mRegistrations[registration.listener] === registration) {
                callback()
            }
        }
        mMainHandler.postAtTime(task, registration.listener, SystemClock.uptimeMillis())
    }

    /**
     * 一次设备监听注册
     *
     * @property filter 本次监听的设备过滤规则
     * @property listener 设备变化回调
     * @property onError 监听错误回调
     */
    private class Registration(
        val filter: UsbDeviceFilter,
        val listener: UsbDeviceChangeListener,
        val onError: UsbChangeListener<Exception>?
    )
}
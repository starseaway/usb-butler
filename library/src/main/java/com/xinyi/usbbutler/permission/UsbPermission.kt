package com.xinyi.usbbutler.permission

import android.app.PendingIntent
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
import androidx.core.content.ContextCompat
import com.xinyi.usbbutler.device.UsbDevices
import com.xinyi.usbbutler.device.model.UsbDeviceId
import com.xinyi.usbbutler.error.UsbException
import com.xinyi.usbbutler.models.UsbResult
import java.util.Collections
import java.util.IdentityHashMap
import java.util.UUID

/**
 * 查询 USB 访问权限、发起系统申请并交付授权结果
 *
 * @property context 应用上下文
 * @property usbManager 系统 USB 管理器
 *
 * @author 杨耿雷
 * @date 2026/12/23 12:05
 */
class UsbPermission(private val context: Context, private val usbManager: UsbManager) {

    companion object {

        /**
         * 系统授权结果携带的请求标识字段
         */
        private const val EXTRA_REQUEST_TOKEN = "com.xinyi.usbbutler.PERMISSION_REQUEST_TOKEN"

        /**
         * 查询设备访问权限
         *
         * @param usbManager 系统 USB 服务
         * @param device 目标 USB 设备
         * @return true 表示已经获得访问权限
         */
        fun hasPermission(usbManager: UsbManager, device: UsbDevice): Boolean =
            usbManager.hasPermission(device)

        /**
         * 从 Intent 附加数据中获取 USB 设备
         *
         * @param intent 系统广播 Intent
         * @return USB 设备，不存在则返回 null
         */
        @Suppress("DEPRECATION")
        fun getDevice(intent: Intent): UsbDevice? =
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
    }

    /**
     * 执行申请、注销和结果交付的主线程队列
     */
    private val mMainHandler = Handler(Looper.getMainLooper())

    /**
     * 为系统授权分配独立的 PendingIntent 请求码
     */
    private var mNextRequestCode = 0

    /**
     * 主线程维护的权限请求
     */
    private val mRequests = mutableMapOf<UsbDeviceId, PermissionRequest>()

    /**
     * 系统授权结果广播 Action
     */
    private val mPermissionAction = "${context.packageName}.usbbutler.USB_PERMISSION"

    /**
     * 待处理请求的广播接收器是否已经注册
     */
    private var isRegistered = false

    /**
     * 接收系统授权结果及待授权设备的拔出事件
     */
    private val mReceiver = object : BroadcastReceiver() {

        /**
         * 分发待处理请求收到的系统广播
         *
         * @param context 广播上下文
         * @param intent 系统广播
         */
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                mPermissionAction -> onPermissionResult(intent)
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val device = getDevice(intent) ?: return

                    onDetached(device)
                }
            }
        }
    }

    /**
     * 申请 USB 访问权限并接收结果
     *
     * 可从任意线程调用。同一设备的待处理申请共享系统结果。
     *
     * @param device 目标 USB 设备
     * @param listener 主线程授权结果回调
     */
    fun request(device: UsbDevice, listener: UsbPermissionListener) {
        val request = Runnable { requestOnMain(device, listener) }
        mMainHandler.postAtTime(request, listener, SystemClock.uptimeMillis())
    }

    /**
     * 注销 USB 权限监听器
     *
     * @param listener 申请时传入的监听器实例
     */
    fun unregisterPermissionListener(listener: UsbPermissionListener) {
        // 清除尚未执行的申请，再移除已经登记的监听器。
        mMainHandler.removeCallbacksAndMessages(listener)
        if (Looper.myLooper() == mMainHandler.looper) {
            removeListener(listener)
        } else {
            mMainHandler.post { removeListener(listener) }
        }
    }

    /**
     * 从所有已发起的申请中移除监听器
     *
     * @param listener 要移除的监听器
     */
    private fun removeListener(listener: UsbPermissionListener) {
        mRequests.values.forEach { request -> request.listeners.remove(listener) }
    }

    /**
     * 在主线程检查设备并登记权限申请
     *
     * @param device 目标 USB 设备
     * @param listener 授权结果回调
     */
    private fun requestOnMain(device: UsbDevice, listener: UsbPermissionListener) {
        val id = UsbDeviceId.from(device)
        if (!UsbDevices.isAttached(usbManager, id)) {
            listener.onPermissionResult(device, UsbResult.Failure(UsbException.DeviceNotFound(id)))
            return
        }
        if (hasPermission(usbManager, device)) {
            listener.onPermissionResult(device, UsbResult.Success(device))
            return
        }

        try {
            val request = mRequests[id] ?: registerRequest(device, id)
            request.listeners.add(listener)
        } catch (error: UsbException) {
            listener.onPermissionResult(device, UsbResult.Failure(error))
        }
    }

    /**
     * 登记新的请求并发起系统权限申请
     *
     * @param device 目标 USB 设备
     * @param id 目标设备标识
     * @return 已登记的权限请求
     */
    private fun registerRequest(device: UsbDevice, id: UsbDeviceId): PermissionRequest {
        val request = PermissionRequest()
        mRequests[id] = request
        try {
            registerReceiver()

            // 注册广播期间设备可能已拔出
            if (!UsbDevices.isAttached(usbManager, id)) {
                throw UsbException.DeviceNotFound(id)
            }

            requestFromSystem(device, request.token)
        } catch (error: Exception) {
            removeRequest(id)
            if (error is UsbException) {
                throw error
            }
            throw UsbException.PermissionDenied(id)
        }
        return request
    }

    /**
     * 处理系统权限申请结果
     *
     * @param intent 系统返回的授权结果广播
     */
    private fun onPermissionResult(intent: Intent) {
        val device = getDevice(intent) ?: return
        val token = intent.getStringExtra(EXTRA_REQUEST_TOKEN) ?: return
        val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
        val id = UsbDeviceId.from(device)
        // 忽略已结束请求迟到的结果，避免消费同设备的新请求。
        if (mRequests[id]?.token != token) {
            return
        }
        val result = if (granted && hasPermission(usbManager, device)) {
            UsbResult.Success(device)
        } else {
            UsbResult.Failure(UsbException.PermissionDenied(id))
        }
        finishRequest(device, id, result)
    }

    /**
     * 处理设备拔出事件
     *
     * @param device 已拔出的 USB 设备
     */
    private fun onDetached(device: UsbDevice) {
        val id = UsbDeviceId.from(device)
        finishRequest(device, id, UsbResult.Failure(UsbException.DeviceNotFound(id)))
    }

    /**
     * 在处理首个待授权请求时注册接收器
     */
    private fun registerReceiver() {
        if (isRegistered) {
            return
        }

        val filter = IntentFilter(mPermissionAction).apply {
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(context, mReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        isRegistered = true
    }

    /**
     * 移除已结束的请求，并在待处理集合为空时注销接收器
     *
     * @param id 请求对应的 USB 设备标识
     */
    private fun removeRequest(id: UsbDeviceId) {
        mRequests.remove(id)
        if (mRequests.isEmpty() && isRegistered) {
            isRegistered = false
            runCatching { context.unregisterReceiver(mReceiver) }
        }
    }

    /**
     * 交付权限结果并清理已完成的请求
     *
     * @param device 申请对应的 USB 设备
     * @param id 设备标识
     * @param result 本次授权结果
     */
    private fun finishRequest(
        device: UsbDevice,
        id: UsbDeviceId,
        result: UsbResult<UsbDevice>
    ) {
        val request = mRequests[id] ?: return
        try {
            // 回调执行期间仍可注销其他尚未交付的监听器。
            for (listener in request.listeners.toList()) {
                if (request.listeners.remove(listener)) {
                    listener.onPermissionResult(device, result)
                }
            }
        } finally {
            removeRequest(id)
        }
    }

    /**
     * 向系统发起 USB 访问权限申请
     *
     * @param device 目标 USB 设备
     * @param token 本次申请的唯一标识
     * @throws UsbException.PermissionDenied 系统拒绝发起申请时抛出
     */
    private fun requestFromSystem(device: UsbDevice, token: String) {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_ONE_SHOT
        }

        val intent = Intent(mPermissionAction).setPackage(context.packageName)
            .putExtra(EXTRA_REQUEST_TOKEN, token)
        try {
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                ++mNextRequestCode,
                intent,
                flags
            )
            usbManager.requestPermission(device, pendingIntent)
        } catch (_: Exception) {
            throw UsbException.PermissionDenied(UsbDeviceId.from(device))
        }
    }

    /**
     * 一次系统权限申请
     *
     * @property token 当前申请的唯一标识
     * @property listeners 等待本次授权结果的监听器
     */
    private class PermissionRequest(
        val token: String = UUID.randomUUID().toString(),
        val listeners: MutableSet<UsbPermissionListener> = Collections.newSetFromMap(IdentityHashMap())
    )
}

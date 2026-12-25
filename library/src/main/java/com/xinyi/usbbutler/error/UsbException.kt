package com.xinyi.usbbutler.error

import com.xinyi.usbbutler.device.model.UsbDeviceId

/**
 * UsbButler 所有可预期操作异常的基类
 *
 * @param message 异常说明
 * @param cause 原始异常
 *
 * @author 杨耿雷
 * @date 2026/12/22 16:19
 */
sealed class UsbException(message: String, cause: Throwable? = null) : Exception(message, cause) {

    /**
     * 当前 Android 设备不支持 USB Host 模式
     */
    class HostNotSupported : UsbException("This Android device does not support USB host mode")

    /**
     * 指定 USB 设备不存在或已拔出
     *
     * @property deviceId 目标设备标识
     */
    class DeviceNotFound(val deviceId: UsbDeviceId) : UsbException("USB device is no longer attached: $deviceId")

    /**
     * USB 设备访问权限被拒绝
     *
     * @property deviceId 目标设备标识
     */
    class PermissionDenied(val deviceId: UsbDeviceId) : UsbException("USB permission was denied: $deviceId")

    /**
     * USB 设备连接打开失败
     *
     * @property deviceId 目标设备标识
     */
    class ConnectionFailed(val deviceId: UsbDeviceId) : UsbException("Unable to open USB device: $deviceId")

    /**
     * USB 设备连接已经断开
     *
     * @property deviceId 目标设备标识
     */
    class Disconnected(val deviceId: UsbDeviceId) : UsbException("USB device was disconnected: $deviceId")

    /**
     * USB 接口声明失败
     *
     * @property interfaceId 接口 ID
     */
    class InterfaceClaimFailed(val interfaceId: Int) : UsbException("Unable to claim USB interface: $interfaceId")

    /**
     * 系统未授予 USB 存储接口的独占访问权
     *
     * @property deviceId 目标设备标识
     * @param cause 系统拒绝声明接口的异常
     */
    class StorageInterfaceBusy(val deviceId: UsbDeviceId, cause: Throwable) :
        UsbException("Unable to claim USB mass storage interface: $deviceId", cause)

    /**
     * USB 数据传输失败
     *
     * @param message 失败说明
     */
    class TransferFailed(message: String) : UsbException(message)

    /**
     * 存储访问失败
     *
     * @param message 失败说明
     * @param cause 原始异常
     */
    class StorageAccess(message: String, cause: Throwable? = null) : UsbException(message, cause)
}
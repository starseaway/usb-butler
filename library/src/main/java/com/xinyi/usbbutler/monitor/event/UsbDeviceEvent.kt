package com.xinyi.usbbutler.monitor.event

import android.hardware.usb.UsbDevice

/**
 * USB 设备插拔事件
 *
 * @author 杨耿雷
 * @date 2026/12/22 13:26
 */
sealed class UsbDeviceEvent {

    /**
     * 发生变化的 USB 设备
     */
    abstract val device: UsbDevice

    /**
     * USB 设备插入事件
     *
     * @property device 新插入的 USB 设备
     */
    data class Attached(override val device: UsbDevice) : UsbDeviceEvent()

    /**
     * USB 设备拔出事件
     *
     * @property device 已拔出的 USB 设备
     */
    data class Detached(override val device: UsbDevice) : UsbDeviceEvent()
}
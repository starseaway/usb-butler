package com.xinyi.usbbutler.device.model

import android.hardware.usb.UsbDevice

/**
 * 可跨设备列表刷新稳定比较的 USB 设备标识
 *
 * @property deviceName Linux USB 设备节点名称
 * @property vendorId 厂商 ID
 * @property productId 产品 ID
 *
 * @author 杨耿雷
 * @date 2026/12/22 13:17
 */
data class UsbDeviceId(
    val deviceName: String,
    val vendorId: Int,
    val productId: Int
) {
    companion object {

        /**
         * 从系统 USB 设备创建稳定标识
         *
         * @param device 系统 USB 设备
         * @return 设备稳定标识
         */
        @JvmStatic
        fun from(device: UsbDevice) = UsbDeviceId(device.deviceName, device.vendorId, device.productId)
    }
}
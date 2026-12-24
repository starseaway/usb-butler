package com.xinyi.usbbutler.device.model

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbInterface
import android.os.Build

/**
 * 便于展示和诊断的设备描述快照
 *
 * @property id USB 设备稳定标识
 * @property deviceClass 设备类别
 * @property deviceSubclass 设备子类别
 * @property deviceProtocol 设备协议
 * @property manufacturerName 厂商名称；系统不可用时为 null
 * @property productName 产品名称；系统不可用时为 null
 * @property serialNumber 序列号；无权限或系统不可用时为 null
 * @property interfaces 接口描述快照列表
 *
 * @author 杨耿雷
 * @date 2026/12/22 14:09
 */
data class UsbDeviceInfo(
    val id: UsbDeviceId,
    val deviceClass: Int,
    val deviceSubclass: Int,
    val deviceProtocol: Int,
    val manufacturerName: String?,
    val productName: String?,
    val serialNumber: String?,
    val interfaces: List<UsbInterfaceInfo>
) {
    companion object {
        /**
         * 从系统 USB 设备创建描述快照
         *
         * @param device 系统 USB 设备
         * @return 设备描述快照
         */
        @JvmStatic
        fun from(device: UsbDevice): UsbDeviceInfo = UsbDeviceInfo(
            id = UsbDeviceId.from(device),
            deviceClass = device.deviceClass,
            deviceSubclass = device.deviceSubclass,
            deviceProtocol = device.deviceProtocol,
            manufacturerName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                runCatching { device.manufacturerName }.getOrNull()
            } else null,
            productName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                runCatching { device.productName }.getOrNull()
            } else null,
            serialNumber = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                runCatching { device.serialNumber }.getOrNull()
            } else null,
            interfaces = device.interfaces.map(UsbInterfaceInfo::from).toList()
        )
    }
}

/**
 * 按索引遍历设备接口
 */
internal val UsbDevice.interfaces: Sequence<UsbInterface>
    get() = sequence {
        for (index in 0 until interfaceCount) {
            yield(getInterface(index))
        }
    }
package com.xinyi.usbbutler.device.model

import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.os.Build

/**
 * USB 接口描述快照
 *
 * @property id 接口 ID
 * @property alternateSetting alternate setting 值
 * @property interfaceClass 接口类别
 * @property interfaceSubclass 接口子类别
 * @property interfaceProtocol 接口协议
 * @property endpoints 端点描述快照列表
 *
 * @author 杨耿雷
 * @date 2026/12/22 13:57
 */
data class UsbInterfaceInfo(
    val id: Int,
    val alternateSetting: Int,
    val interfaceClass: Int,
    val interfaceSubclass: Int,
    val interfaceProtocol: Int,
    val endpoints: List<UsbEndpointInfo>
) {
    companion object {
        /**
         * 从系统 USB 接口创建描述快照
         *
         * @param value 系统 USB 接口
         * @return 接口描述快照
         */
        fun from(value: UsbInterface) = UsbInterfaceInfo(
            id = value.id,
            alternateSetting = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                value.alternateSetting
            } else 0,
            interfaceClass = value.interfaceClass,
            interfaceSubclass = value.interfaceSubclass,
            interfaceProtocol = value.interfaceProtocol,
            endpoints = value.endpoints.map(UsbEndpointInfo::from).toList()
        )
    }
}

/**
 * 按索引遍历接口端点
 */
private val UsbInterface.endpoints: Sequence<UsbEndpoint>
    get() = sequence { for (index in 0 until endpointCount) yield(getEndpoint(index)) }

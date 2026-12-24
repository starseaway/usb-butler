package com.xinyi.usbbutler.device.model

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbEndpoint

/**
 * USB 端点描述快照
 *
 * @property address 端点地址
 * @property direction 端点方向
 * @property type 端点传输类型
 * @property maxPacketSize 最大数据包大小
 * @property interval 轮询间隔
 *
 * @author 杨耿雷
 * @date 2026/12/22 13:48
 */
data class UsbEndpointInfo(
    val address: Int,
    val direction: Int,
    val type: Int,
    val maxPacketSize: Int,
    val interval: Int
) {

    /**
     * 当前端点是否为输入端点
     */
    val isInput: Boolean get() = direction == UsbConstants.USB_DIR_IN

    companion object {
        /**
         * 从系统 USB 端点创建描述快照
         *
         * @param value 系统 USB 端点
         * @return 端点描述快照
         */
        fun from(value: UsbEndpoint) = UsbEndpointInfo(
            address = value.address,
            direction = value.direction,
            type = value.type,
            maxPacketSize = value.maxPacketSize,
            interval = value.interval
        )
    }
}
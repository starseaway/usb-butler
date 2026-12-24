package com.xinyi.usbbutler.device.filter

import android.hardware.usb.UsbDevice

/**
 * USB 设备过滤条件
 *
 * 值为 null 的字段不参与匹配。
 *
 * @property vendorId 厂商 ID
 * @property productId 产品 ID
 * @property deviceClass 设备类别
 * @property deviceSubclass 设备子类别
 * @property deviceProtocol 设备协议
 * @property interfaceClass 接口类别
 * @property interfaceSubclass 接口子类别
 * @property interfaceProtocol 接口协议
 *
 * @author 杨耿雷
 * @date 2026/12/23 11:54
 */
data class UsbDeviceFilter(
    val vendorId: Int? = null,
    val productId: Int? = null,
    val deviceClass: Int? = null,
    val deviceSubclass: Int? = null,
    val deviceProtocol: Int? = null,
    val interfaceClass: Int? = null,
    val interfaceSubclass: Int? = null,
    val interfaceProtocol: Int? = null
) {

    companion object {

        /**
         * 匹配全部 USB 设备的过滤器
         */
        @JvmField
        val ALL = UsbDeviceFilter()
    }

    /**
     * 判断设备是否符合过滤条件
     *
     * 同时设置设备条件和接口条件时，设备描述符或任一接口描述符匹配即可。
     *
     * @param device 待检查的 USB 设备
     * @return true 表示设备符合过滤条件
     */
    fun matches(device: UsbDevice): Boolean {
        // 未设置任何条件时，直接匹配全部设备
        if (this == ALL) {
            return true
        }

        // VID 和 PID 是独立的前置条件，任一已配置字段不符即排除设备
        if (vendorId != null && device.vendorId != vendorId) {
            return false
        }
        if (productId != null && device.productId != productId) {
            return false
        }

        val hasDeviceCriteria = deviceClass != null ||
            deviceSubclass != null ||
            deviceProtocol != null
        val hasInterfaceCriteria = interfaceClass != null ||
            interfaceSubclass != null ||
            interfaceProtocol != null

        // 只有 VID 或 PID 条件时，前置检查已经给出结果
        if (!hasDeviceCriteria && !hasInterfaceCriteria) {
            return true
        }

        // 两组条件都存在时，设备描述符匹配后即可跳过接口遍历
        if (hasDeviceCriteria) {
            val deviceTypeMatches = matchesType(
                device.deviceClass,
                device.deviceSubclass,
                device.deviceProtocol
            )
            if (deviceTypeMatches) {
                return true
            }
        }

        return hasInterfaceCriteria && matchesAnyInterface(device)
    }

    /**
     * 判断是否有一个接口满足全部接口条件
     *
     * @param device 待检查的 USB 设备
     * @return true 表示存在匹配接口
     */
    private fun matchesAnyInterface(device: UsbDevice): Boolean {
        for (index in 0 until device.interfaceCount) {
            val usbInterface = device.getInterface(index)
            val classMatches = interfaceClass == null || usbInterface.interfaceClass == interfaceClass
            val subclassMatches = interfaceSubclass == null || usbInterface.interfaceSubclass == interfaceSubclass
            val protocolMatches = interfaceProtocol == null || usbInterface.interfaceProtocol == interfaceProtocol

            // 类别、子类别和协议必须在同一个接口上匹配
            if (classMatches && subclassMatches && protocolMatches) {
                return true
            }
        }

        return false
    }

    /**
     * 判断类别、子类别和协议是否匹配设备条件
     *
     * @param deviceClass 实际设备类别
     * @param subclass 实际设备子类别
     * @param protocol 实际设备协议
     * @return true 表示所有已设置条件均匹配
     */
    private fun matchesType(deviceClass: Int, subclass: Int, protocol: Int): Boolean {
        // 未设置的字段视为匹配
        val classMatches = this.deviceClass == null || this.deviceClass == deviceClass
        val subclassMatches = deviceSubclass == null || deviceSubclass == subclass
        val protocolMatches = deviceProtocol == null || deviceProtocol == protocol

        return classMatches && subclassMatches && protocolMatches
    }
}

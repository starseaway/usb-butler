package com.xinyi.usbbutler.device

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import com.xinyi.usbbutler.device.filter.UsbDeviceFilter
import com.xinyi.usbbutler.device.model.UsbDeviceId
import com.xinyi.usbbutler.device.model.UsbDeviceInfo

/**
 * 查询系统 USB 设备及其描述信息
 *
 * @author 杨耿雷
 * @date 2026/12/23 09:26
 */
internal object UsbDevices {

    /**
     * 检查系统是否支持 USB Host
     *
     * @param context 应用上下文
     * @return true 表示系统声明支持 USB Host
     */
    fun isHostSupported(context: Context): Boolean {
        return context.packageManager.hasSystemFeature(PackageManager.FEATURE_USB_HOST)
    }

    /**
     * 按设备节点名称排序查询当前接入的设备
     *
     * @param usbManager 系统 USB 服务
     * @param globalFilter 全局设备过滤规则
     * @param filter 本次查询附加的设备过滤规则
     * @return 同时符合两组规则的设备列表
     */
    fun find(
        usbManager: UsbManager,
        globalFilter: UsbDeviceFilter,
        filter: UsbDeviceFilter = UsbDeviceFilter.ALL
    ): List<UsbDevice> {
        return usbManager.deviceList.values.filter { device ->
            globalFilter.matches(device) && filter.matches(device)
        }.sortedBy { device ->
            device.deviceName
        }
    }

    /**
     * 检查设备仍然接入系统
     *
     * @param usbManager 系统 USB 服务
     * @param id 目标设备标识
     * @return true 表示当前节点上的设备标识一致
     */
    fun isAttached(usbManager: UsbManager, id: UsbDeviceId): Boolean {
        return usbManager.deviceList[id.deviceName]?.let(UsbDeviceId::from) == id
    }

    /**
     * 获取设备描述快照
     *
     * @param device 目标 USB 设备
     * @return 设备、接口与端点描述
     */
    fun describe(device: UsbDevice): UsbDeviceInfo = UsbDeviceInfo.from(device)
}
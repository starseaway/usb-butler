package com.xinyi.usbbutler.monitor.listener

import android.hardware.usb.UsbDevice
import androidx.annotation.MainThread
import com.xinyi.usbbutler.monitor.event.UsbDeviceEvent

/**
 * 接收 USB 设备列表及插拔变化
 *
 * @author 杨耿雷
 * @date 2026/12/23 10:38
 */
fun interface UsbDeviceChangeListener {

    /**
     * 接收符合本次监听条件的设备列表及变化
     *
     * @param devices 当前设备列表快照
     * @param events 自上次通知以来的插拔事件，首次通知为空
     */
    @MainThread
    fun onDevicesChanged(devices: List<UsbDevice>, events: List<UsbDeviceEvent>)
}
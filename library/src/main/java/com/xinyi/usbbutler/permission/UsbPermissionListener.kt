package com.xinyi.usbbutler.permission

import android.hardware.usb.UsbDevice
import androidx.annotation.MainThread
import com.xinyi.usbbutler.models.UsbResult

/**
 * 接收指定 USB 设备的权限申请结果
 *
 * @author 杨耿雷
 * @date 2026/12/23 12:16
 */
fun interface UsbPermissionListener {

    /**
     * 交付 USB 权限申请结果
     *
     * @param device 本次申请对应的设备
     * @param result 授权结果
     */
    @MainThread
    fun onPermissionResult(device: UsbDevice, result: UsbResult<UsbDevice>)
}
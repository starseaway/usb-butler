package com.xinyi.app.usbbutler.ui.formatter

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import androidx.annotation.StringRes
import com.xinyi.app.usbbutler.R

/**
 * USB 设备信息文案格式化器
 *
 * 将 USB 规范中的数值类别转换为面向用户的可读名称，避免页面直接展示含义不明确的类别编号。
 *
 * @author 杨耿雷
 * @date 2026/12/23 11:35
 */
internal object UsbDeviceTextFormatter {

    /**
     * 格式化 USB 设备类型
     *
     * 设备声明了具体类别时直接显示该类别。
     *
     * 类别为零时，汇总已识别的接口类别。
     *
     * @param context 页面上下文
     * @param device 系统 USB 设备
     * @return 去重后的类别名称，无法识别时返回未知设备文案
     */
    fun formatType(context: Context, device: UsbDevice): String {
        val typeResources = if (device.deviceClass == UsbConstants.USB_CLASS_PER_INTERFACE) {
            (0 until device.interfaceCount)
                .mapNotNull { index ->
                    classNameResource(device.getInterface(index).interfaceClass)
                }
                .distinct()
        } else {
            listOfNotNull(classNameResource(device.deviceClass))
        }

        if (typeResources.isEmpty()) {
            return context.getString(R.string.type_unknown)
        }

        return typeResources.joinToString(separator = " / ") { context.getString(it) }
    }

    /**
     * 查找 USB 类别对应的名称资源
     *
     * @param usbClass USB 规范类别编号
     * @return 类别名称资源 ID，无法识别时返回 null
     */
    @StringRes
    private fun classNameResource(usbClass: Int): Int? =
        when (usbClass) {
            UsbConstants.USB_CLASS_AUDIO -> R.string.type_audio
            UsbConstants.USB_CLASS_COMM -> R.string.type_communication
            UsbConstants.USB_CLASS_HID -> R.string.type_hid
            UsbConstants.USB_CLASS_PHYSICA -> R.string.type_physical
            UsbConstants.USB_CLASS_STILL_IMAGE -> R.string.type_image
            UsbConstants.USB_CLASS_PRINTER -> R.string.type_printer
            UsbConstants.USB_CLASS_MASS_STORAGE -> R.string.type_storage
            UsbConstants.USB_CLASS_HUB -> R.string.type_hub
            UsbConstants.USB_CLASS_CDC_DATA -> R.string.type_cdc_data
            UsbConstants.USB_CLASS_CSCID -> R.string.type_smart_card
            UsbConstants.USB_CLASS_CONTENT_SEC -> R.string.type_security
            UsbConstants.USB_CLASS_VIDEO -> R.string.type_video
            UsbConstants.USB_CLASS_WIRELESS_CONTROLLER -> R.string.type_wireless
            UsbConstants.USB_CLASS_MISC -> R.string.type_misc
            UsbConstants.USB_CLASS_APP_SPEC -> R.string.type_app_specific
            UsbConstants.USB_CLASS_VENDOR_SPEC -> R.string.type_vendor_specific
            else -> null
        }
}
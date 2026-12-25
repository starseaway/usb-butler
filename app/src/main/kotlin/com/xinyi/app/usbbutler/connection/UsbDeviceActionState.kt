package com.xinyi.app.usbbutler.connection

/**
 * USB 设备条目的操作状态
 *
 * @author 杨耿雷
 * @date 2026/12/23 11:08
 */
enum class UsbDeviceActionState {

    /**
     * 尚未获得 USB 访问权限
     */
    NEEDS_PERMISSION,

    /**
     * 已授权，可打开设备会话
     */
    READY,

    /**
     * 正在打开设备会话
     */
    OPENING,

    /**
     * 设备会话已打开
     */
    ACTIVE,

    /**
     * 正在释放设备会话
     */
    RELEASING
}
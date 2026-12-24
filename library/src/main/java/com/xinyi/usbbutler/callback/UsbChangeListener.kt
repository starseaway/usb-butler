package com.xinyi.usbbutler.callback

/**
 * USB 变更监听接口
 *
 * @author 杨耿雷
 * @date 2026/12/23 11:55
 */
fun interface UsbChangeListener<T> {

    /**
     * 接收本次事件或状态
     *
     * @param value 事件或状态快照
     */
    fun onChanged(value: T)
}
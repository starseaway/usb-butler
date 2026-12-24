package com.xinyi.usbbutler.models

import com.xinyi.usbbutler.error.UsbException

/**
 * 通用操作结果
 *
 * @author 杨耿雷
 * @date 2026/12/22 15:31
 */
sealed class UsbResult<out T> {

    /**
     * 操作成功结果
     *
     * @property value 操作返回值
     *
     * @author 杨耿雷
     * @date 2026/12/22 15:38
     */
    data class Success<T>(val value: T) : UsbResult<T>()

    /**
     * 操作失败结果
     *
     * @property error UsbButler 统一异常
     *
     * @author 杨耿雷
     * @date 2026/12/22 15:45
     */
    data class Failure(val error: UsbException) : UsbResult<Nothing>()
}
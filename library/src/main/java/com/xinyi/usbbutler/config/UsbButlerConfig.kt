package com.xinyi.usbbutler.config

import com.xinyi.usbbutler.device.filter.UsbDeviceFilter

/**
 * UsbButler 初始化配置
 *
 * @property transferChunkSize 单次 Bulk 传输的默认分块大小
 * @property deviceFilter 设备列表、查询与插拔事件的全局过滤规则
 *
 * @author 杨耿雷
 * @date 2026/12/23 10:17
 */
class UsbButlerConfig private constructor(
    val transferChunkSize: Int,
    val deviceFilter: UsbDeviceFilter
) {

    companion object {

        /** 默认 Bulk 传输分块大小 */
        const val DEFAULT_TRANSFER_CHUNK_SIZE = 16 * 1024

        /**
         * 创建默认配置
         *
         * @return 使用默认参数构建的配置
         */
        @JvmStatic
        fun defaultConfig(): UsbButlerConfig = Builder().build()
    }

    /**
     * UsbButler 配置构建器
     */
    class Builder {

        /**
         * 单次 Bulk 传输的默认分块大小
         */
        private var transferChunkSize = DEFAULT_TRANSFER_CHUNK_SIZE

        /**
         * 设备发现与监听的全局过滤规则
         */
        private var deviceFilter = UsbDeviceFilter.ALL

        /**
         * 设置 Bulk 传输分块大小
         *
         * @param chunkSize 分块字节数，必须大于 0
         * @return 当前配置构建器
         * @throws IllegalArgumentException chunkSize 小于或等于 0 时抛出
         */
        fun setTransferChunkSize(chunkSize: Int) = apply {
            require(chunkSize > 0) {
                "transferChunkSize must be greater than 0"
            }
            transferChunkSize = chunkSize
        }

        /**
         * 设置设备发现与监听的全局过滤规则
         *
         * @param filter 全局规则，使用 [UsbDeviceFilter.ALL] 匹配全部设备
         * @return 当前配置构建器
         */
        fun setDeviceFilter(filter: UsbDeviceFilter) = apply {
            deviceFilter = filter
        }

        /**
         * 构建 UsbButler 配置
         *
         * @return 不可变配置对象
         */
        fun build() = UsbButlerConfig(
            transferChunkSize = transferChunkSize,
            deviceFilter = deviceFilter
        )
    }
}
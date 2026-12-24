package com.xinyi.usbbutler.callback

import java.io.Closeable

/**
 * 保存调用方传入的最新状态快照，并在快照变化时通知订阅者
 *
 * @param T 调用方指定的状态快照类型
 * @param initial 订阅时可读取的初始快照
 *
 * @author 杨耿雷
 * @date 2026/12/23 11:57
 */
internal class UsbStatePublisher<T : Any>(initial: T) {

    /**
     * 状态变化的回调分发器
     */
    private val mCallbacks = UsbCallbackDispatcher<T>()

    /**
     * 当前状态快照
     */
    @Volatile
    var value: T = initial
        private set

    /**
     * 在状态变化时保存并发布新快照
     *
     * @param next 待保存的新状态
     */
    @Synchronized
    fun update(next: T) {
        if (value == next) {
            return
        }
        value = next
        mCallbacks.publish(next)
    }

    /**
     * 订阅当前状态及后续变化
     *
     * @param listener 接收状态快照的回调
     * @return 用于注销该回调的句柄
     */
    @Synchronized
    fun subscribe(listener: UsbChangeListener<T>): Closeable {
        return mCallbacks.subscribe(listener, value)
    }
}
package com.xinyi.usbbutler.callback

import android.os.Handler
import android.os.Looper
import java.io.Closeable
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 管理回调订阅并在 Android 主线程投递数据
 *
 * @param T 回调接收的数据类型
 *
 * @author 杨耿雷
 * @date 2026/12/23 11:41
 */
internal class UsbCallbackDispatcher<T> {

    /**
     * 主线程回调调度器
     */
    private val mMainHandler = Handler(Looper.getMainLooper())

    /**
     * 已注册的回调
     */
    private val mListeners = CopyOnWriteArrayList<UsbChangeListener<T>>()

    /**
     * 注册回调
     *
     * @param listener 接收数据的回调
     * @param initial 注册后立即排队投递的可选初始值
     * @return 用于注销该回调的句柄
     */
    fun subscribe(listener: UsbChangeListener<T>, initial: T? = null): Closeable {
        val entry = UsbChangeListener<T> { value ->
            listener.onChanged(value)
        }
        mListeners.add(entry)
        if (initial != null) {
            post(entry, initial)
        }

        return Closeable {
            mListeners.remove(entry)
        }
    }

    /**
     * 向已注册的回调投递数据
     *
     * @param value 待投递的数据
     */
    fun publish(value: T) {
        mListeners.forEach { listener ->
            post(listener, value)
        }
    }

    /**
     * 排队投递数据，执行时以当前注册状态为准
     *
     * @param listener 已登记的回调
     * @param value 待投递的数据
     */
    private fun post(listener: UsbChangeListener<T>, value: T) {
        mMainHandler.post {
            if (listener in mListeners) {
                listener.onChanged(value)
            }
        }
    }
}
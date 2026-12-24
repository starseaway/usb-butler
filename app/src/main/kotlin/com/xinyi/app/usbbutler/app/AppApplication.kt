package com.xinyi.app.usbbutler.app

import androidx.multidex.MultiDexApplication
import com.xinyi.androidbasic.app.ActivityManager
import com.xinyi.androidbasic.app.AppContext
import com.xinyi.device.DeviceContext
import com.xinyi.usbbutler.UsbButler

/**
 * 示例应用入口
 *
 * @author 杨耿雷
 * @date 2026/12/23 10:56
 */
class AppApplication : MultiDexApplication() {

    override fun onCreate() {
        super.onCreate()

        AppContext.init(this)
        ActivityManager.instance.init(this)
        DeviceContext.init(this)

        UsbButler.init(this)
    }
}
package com.xinyi.app.usbbutler.ui.dialog

import android.os.Message
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import com.xinyi.androidbasic.R as BasicR
import com.xinyi.androidbasic.base.dialog.BaseViewBindingDialog
import com.xinyi.app.usbbutler.R
import com.xinyi.app.usbbutler.databinding.DialogUsbDriveBinding
import com.xinyi.usbbutler.storage.drive.UsbDrive

/**
 * 单个 USB 存储设备的文件读写示例弹窗
 *
 * @property activity 宿主页面
 * @property drive 当前设备条目已打开的存储会话
 *
 * @author 杨耿雷
 * @date 2026/12/24 17:25
 */
internal class UsbDriveSampleDialog(
    private val activity: AppCompatActivity,
    val drive: UsbDrive
) : BaseViewBindingDialog<DialogUsbDriveBinding>(activity, BasicR.style.BaseDialogTheme) {

    companion object {

        /** 分区根目录下的示例文件路径 */
        private const val EXAMPLE_FILE = "/UsbButler/read-write-demo.txt"

        /** 随 Demo 打包的 UTF-8 示例文本 */
        private const val EXAMPLE_ASSET = "usb-drive-demo.txt"

        /** 弹窗预览允许读取的最大字节数 */
        private const val MAX_PREVIEW_BYTES = 64 * 1024

        /** 写入示例文本的工作消息 */
        private const val MSG_WRITE = 1

        /** 读取示例文本的工作消息 */
        private const val MSG_READ = 2
    }

    /**
     * 返回弹窗布局
     */
    override fun initLayoutId(): Int = R.layout.dialog_usb_drive

    /**
     * 设置居中弹窗的宽高和动画
     */
    override fun initParams() {
        super.initParams()
        window?.setLayout(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT
        )
        setWindowAnimations(ANIM_IOS)
        setGravity(Gravity.CENTER)
        setBackgroundDimAmount(0.55F)
    }

    /**
     * 显示示例文件的固定路径
     */
    override fun initViews() {
        super.initViews()
        binding.tvDrivePath.text = EXAMPLE_FILE
    }

    /**
     * 注册关闭、写入和读取按钮的点击监听
     */
    override fun initListeners() {
        super.initListeners()
        binding.btnDriveClose.setOnClickListener(this)
        binding.btnDriveWrite.setOnClickListener(this)
        binding.btnDriveRead.setOnClickListener(this)
    }

    /**
     * 处理弹窗按钮点击
     *
     * @param view 点击的按钮
     */
    override fun onClick(view: View) {
        when (view.id) {
            R.id.btn_drive_close -> dismiss()
            R.id.btn_drive_write -> startOperation(MSG_WRITE)
            R.id.btn_drive_read -> startOperation(MSG_READ)
        }
    }

    /**
     * 在基础弹窗的工作线程中执行读写消息
     *
     * @param msg 文件操作消息
     * @return true 表示消息已经处理
     */
    override fun handleMessage(msg: Message): Boolean {
        when (msg.what) {
            MSG_WRITE -> runOperation(
                action = {
                    val data = activity.assets.open(EXAMPLE_ASSET).use { it.readBytes() }
                    drive.write(EXAMPLE_FILE, data)
                    data.size
                },
                onSuccess = { bytes ->
                    binding.tvDriveStatus.text = context.getString(R.string.drive_write_done, bytes)
                }
            )

            MSG_READ -> runOperation(
                action = { drive.read(EXAMPLE_FILE, maxBytes = MAX_PREVIEW_BYTES) },
                onSuccess = { data ->
                    binding.tvDriveStatus.text =
                        context.getString(R.string.drive_read_done, data.size)
                    binding.tvDriveContent.text = data.toString(Charsets.UTF_8)
                    binding.drivePreview.visibility = View.VISIBLE
                }
            )

            else -> return super.handleMessage(msg)
        }
        return true
    }

    /**
     * 提交文件操作并显示等待状态
     *
     * @param message 文件操作消息
     */
    private fun startOperation(message: Int) {
        binding.btnDriveWrite.isEnabled = false
        binding.btnDriveRead.isEnabled = false
        binding.tvDriveStatus.setText(R.string.drive_sample_running)
        binding.drivePreview.visibility = View.GONE

        sendWorkThreadMessage(message)
    }

    /**
     * 执行文件操作并将结果交给仍在显示的弹窗
     *
     * @param action 工作线程文件操作
     * @param onSuccess 主线程成功回调
     */
    private fun <T> runOperation(action: () -> T, onSuccess: (T) -> Unit) {
        val result = try {
            Result.success(action())
        } catch (error: Exception) {
            Result.failure(error)
        }
        activity.runOnUiThread {
            if (isShowing && !activity.isFinishing && !activity.isDestroyed) {
                binding.btnDriveWrite.isEnabled = true
                binding.btnDriveRead.isEnabled = true
                result.fold(onSuccess, ::showError)
            }
        }
    }

    /**
     * 显示文件操作失败的原因
     *
     * @param error 文件操作异常
     */
    private fun showError(error: Throwable) {
        val reason = error.message ?: error.javaClass.simpleName
        binding.tvDriveStatus.text = context.getString(R.string.drive_sample_failed, reason)
    }
}
package com.xinyi.app.usbbutler.ui.adapter

import android.hardware.usb.UsbDevice
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.xinyi.app.usbbutler.R
import com.xinyi.app.usbbutler.databinding.ItemUsbDeviceBinding
import com.xinyi.app.usbbutler.ui.formatter.UsbDeviceTextFormatter
import com.xinyi.usbbutler.device.model.UsbDeviceId

/**
 * USB 设备条目的连接操作状态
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
     * 已授权，可发起连接
     */
    READY,

    /**
     * 连接已打开，可主动断开
     */
    CONNECTED
}

/**
 * USB 设备条目展示模型
 *
 * @property device 系统 USB 设备
 * @property hasPermission 当前 USB 访问权限
 * @property actionState 连接按钮的当前操作状态
 *
 * @author 杨耿雷
 * @date 2026/12/23 11:03
 */
data class UsbDeviceModel(
    val device: UsbDevice,
    val hasPermission: Boolean,
    val actionState: UsbDeviceActionState
)

/**
 * USB 设备列表适配器
 *
 * @property onDeviceAction 设备主操作回调
 *
 * @author 杨耿雷
 * @date 2026/12/23 11:15
 */
class UsbDeviceAdapter(
    private val onDeviceAction: (UsbDeviceModel) -> Unit
) : ListAdapter<UsbDeviceModel, UsbDeviceAdapter.DeviceViewHolder>(
    DeviceDiffCallback
) {

    /**
     * 创建 USB 设备条目视图持有者
     *
     * @param parent 条目父容器
     * @param viewType 条目视图类型
     * @return 创建完成的视图持有者
     */
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DeviceViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return DeviceViewHolder(ItemUsbDeviceBinding.inflate(inflater, parent, false))
    }

    /**
     * 绑定指定位置的 USB 设备数据
     *
     * @param holder 设备条目视图持有者
     * @param position 数据位置
     */
    override fun onBindViewHolder(holder: DeviceViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    /**
     * USB 设备条目视图持有者
     *
     * @property binding 条目视图绑定对象
     *
     * @author 杨耿雷
     * @date 2026/12/23 11:22
     */
    inner class DeviceViewHolder(private val binding: ItemUsbDeviceBinding) :
        RecyclerView.ViewHolder(binding.root) {

        /**
         * 将设备展示模型绑定到条目视图
         *
         * @param item USB 设备展示模型
         */
        fun bind(item: UsbDeviceModel) {
            val context = binding.root.context
            val device = item.device

            binding.tvDeviceName.text = device.deviceName
            binding.tvVidPid.text = context.getString(
                R.string.vid_pid_format,
                device.vendorId,
                device.productId
            )

            binding.tvDeviceMeta.text = context.getString(
                R.string.device_meta_format,
                UsbDeviceTextFormatter.formatType(context, device),
                device.interfaceCount
            )

            binding.tvPermissionStatus.text = context.getString(
                if (item.hasPermission) {
                    R.string.permission_granted
                } else {
                    R.string.permission_required
                }
            )

            binding.tvDeviceAction.text = context.getString(
                when (item.actionState) {
                    UsbDeviceActionState.NEEDS_PERMISSION -> R.string.request_permission
                    UsbDeviceActionState.READY -> R.string.connect_device
                    UsbDeviceActionState.CONNECTED -> R.string.disconnect
                }
            )

            binding.tvDeviceAction.setOnClickListener {
                onDeviceAction(item)
            }
        }
    }

    /**
     * USB 设备列表差异比较器
     *
     * @author 杨耿雷
     * @date 2026/12/23 11:28
     */
    private object DeviceDiffCallback : DiffUtil.ItemCallback<UsbDeviceModel>() {

        /**
         * 判断两个条目是否代表同一 USB 设备
         *
         * @param oldItem 原条目
         * @param newItem 新条目
         * @return true 表示设备标识相同
         */
        override fun areItemsTheSame(oldItem: UsbDeviceModel, newItem: UsbDeviceModel): Boolean =
            UsbDeviceId.from(oldItem.device) == UsbDeviceId.from(newItem.device)

        /**
         * 判断两个设备条目的展示内容是否完全相同
         *
         * @param oldItem 原条目
         * @param newItem 新条目
         * @return true 表示展示内容未变化
         */
        override fun areContentsTheSame(oldItem: UsbDeviceModel, newItem: UsbDeviceModel): Boolean =
            oldItem == newItem
    }
}
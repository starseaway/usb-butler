package com.xinyi.usbbutler.storage.drive.transport

import android.hardware.usb.UsbConstants
import com.xinyi.usbbutler.connection.UsbConnection
import com.xinyi.usbbutler.device.model.interfaces
import com.xinyi.usbbutler.error.UsbException
import me.jahnen.libaums.core.driver.BlockDeviceDriverFactory
import me.jahnen.libaums.core.fs.UsbFile
import me.jahnen.libaums.core.partition.Partition
import me.jahnen.libaums.core.partition.PartitionTableFactory

/**
 * 初始化 USB 大容量存储接口及其文件系统
 *
 * @author 杨耿雷
 * @date 2026/12/24 17:33
 */
internal object UsbDriveVolume {

    /** SCSI Transparent Command Set 的接口子类别 */
    private const val SCSI_SUBCLASS = 0x06

    /** Bulk-Only Transport 的接口协议 */
    private const val BULK_ONLY_PROTOCOL = 0x50

    /**
     * 取得存储接口的独占访问权并打开首个可用 FAT32 分区
     *
     * @param connection 存储设备连接
     * @param force 是否允许在需要时断开内核存储驱动
     * @return 文件系统根目录
     */
    fun openRoot(connection: UsbConnection, force: Boolean): UsbFile {
        val usbInterface = connection.device.interfaces.firstOrNull {
            it.interfaceClass == UsbConstants.USB_CLASS_MASS_STORAGE &&
                    it.interfaceSubclass == SCSI_SUBCLASS && it.interfaceProtocol == BULK_ONLY_PROTOCOL
        } ?: throw UsbException.StorageAccess("No SCSI Bulk-Only mass storage interface")

        val endpoints = (0 until usbInterface.endpointCount).map(usbInterface::getEndpoint)
            .filter { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK }
        val input = endpoints.firstOrNull { it.direction == UsbConstants.USB_DIR_IN }
            ?: throw UsbException.StorageAccess("No Bulk IN endpoint on mass storage interface")
        val output = endpoints.firstOrNull { it.direction == UsbConstants.USB_DIR_OUT }
            ?: throw UsbException.StorageAccess("No Bulk OUT endpoint on mass storage interface")

        try {
            connection.claimInterface(usbInterface, force)
        } catch (error: UsbException.InterfaceClaimFailed) {
            throw UsbException.StorageInterfaceBusy(connection.mDeviceId, error)
        }

        val communication = UsbDriveCommunication(connection, usbInterface, input, output)
        val blockDevice = BlockDeviceDriverFactory.createBlockDevice(communication, 0)
        blockDevice.init()

        val table = PartitionTableFactory.createPartitionTable(blockDevice)
        val partition = table.partitionTableEntries.firstNotNullOfOrNull { entry ->
            Partition.createPartition(entry, blockDevice)
        } ?: throw UsbException.StorageAccess("No supported FAT32 partition")
        return partition.fileSystem.rootDirectory
    }
}
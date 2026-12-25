package com.xinyi.usbbutler.storage.drive.transport

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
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
     * 检查设备是否提供直接读写所需的存储接口
     *
     * @param device 目标 USB 设备
     * @return 是否存在支持的接口和端点
     */
    fun hasDriveInterface(device: UsbDevice): Boolean = findDriveInterface(device) != null

    /**
     * 取得存储接口的独占访问权并打开首个可用 FAT32 分区
     *
     * @param connection 存储设备连接
     * @param force 是否允许在需要时断开内核存储驱动
     * @return 文件系统根目录
     */
    fun openRoot(connection: UsbConnection, force: Boolean): UsbFile {
        val driveInterface = findDriveInterface(connection.device)
            ?: throw UsbException.StorageAccess("No SCSI Bulk-Only storage interface with Bulk IN and OUT endpoints")

        try {
            connection.claimInterface(driveInterface.usbInterface, force)
        } catch (error: UsbException.InterfaceClaimFailed) {
            throw UsbException.StorageInterfaceBusy(connection.mDeviceId, error)
        }

        val communication = UsbDriveCommunication(
            connection,
            driveInterface.usbInterface,
            driveInterface.input,
            driveInterface.output
        )
        val blockDevice = BlockDeviceDriverFactory.createBlockDevice(communication, 0)
        blockDevice.init()

        val table = PartitionTableFactory.createPartitionTable(blockDevice)
        val partition = table.partitionTableEntries.firstNotNullOfOrNull { entry ->
            Partition.createPartition(entry, blockDevice)
        } ?: throw UsbException.StorageAccess("No supported FAT32 partition")
        return partition.fileSystem.rootDirectory
    }

    /**
     * 查找具备双向 Bulk 端点的 SCSI Bulk-Only 存储接口
     *
     * @param device 目标 USB 设备
     * @return 第一个符合条件的接口，找不到时返回 null
     */
    private fun findDriveInterface(device: UsbDevice): DriveInterface? {
        for (usbInterface in device.interfaces) {
            val isMassStorage = usbInterface.interfaceClass == UsbConstants.USB_CLASS_MASS_STORAGE
            val isScsi = usbInterface.interfaceSubclass == SCSI_SUBCLASS
            val isBulkOnly = usbInterface.interfaceProtocol == BULK_ONLY_PROTOCOL
            if (!isMassStorage || !isScsi || !isBulkOnly) {
                continue
            }

            val input = findBulkEndpoint(usbInterface, UsbConstants.USB_DIR_IN) ?: continue
            val output = findBulkEndpoint(usbInterface, UsbConstants.USB_DIR_OUT) ?: continue
            return DriveInterface(usbInterface, input, output)
        }
        return null
    }

    /**
     * 查找指定方向的 Bulk 端点
     *
     * @param usbInterface USB 存储接口
     * @param direction 端点传输方向
     * @return 符合条件的端点，找不到时返回 null
     */
    private fun findBulkEndpoint(usbInterface: UsbInterface, direction: Int): UsbEndpoint? {
        return (0 until usbInterface.endpointCount).asSequence()
            .map(usbInterface::getEndpoint)
            .firstOrNull { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK && it.direction == direction }
    }

    /**
     * 用于直接存储读写的 USB 接口及端点
     *
     * @property usbInterface 大容量存储接口
     * @property input Bulk IN 端点
     * @property output Bulk OUT 端点
     *
     * @author 杨耿雷
     * @date 2026/12/25 15:42
     */
    private class DriveInterface(
        val usbInterface: UsbInterface,
        val input: UsbEndpoint,
        val output: UsbEndpoint
    )
}
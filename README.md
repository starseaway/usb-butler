# UsbButler 安卓 USB 设备管理与通信库

<div align="center">
  <img src="usb-butler-logo.svg" width="500" alt="UsbButler 项目标识">
</div>

![Version](https://img.shields.io/badge/version-1.0-blue)
![License](https://img.shields.io/badge/license-Apache%202.0-green)
![API](https://img.shields.io/badge/API-19%2B-brightgreen)

> A place for every device to be heard.
>
> 让每个接入的设备，都有机会发声。

## 一、模块简介

UsbButler 是一个 Android USB 设备管理与通信库。

应用可以查询已接入的设备、监听插拔，在需要通信时申请访问权限并打开连接。

连接打开后，可通过 `connection.transfer` 与设备收发数据。

如果只是想读写 U 盘里的文件，可以用 `UsbButler.storage()`。

先在 Android 系统文件选择器中选择 U 盘目录并授权，之后就能查看目录、读取文件或写入数据。
如果只是想读写 U 盘里的文件，可以用 `UsbButler.storage()`。
不同格式的 U 盘能否访问，见 [U 盘文件系统兼容性](#u-盘文件系统兼容性)。

### 核心能力

- **设备发现**　检查 USB Host 支持情况，按 VID、PID、设备类别或接口类别筛选设备，读取设备、接口和端点描述。
- **插拔监听**　返回初始设备列表及后续插拔变化，支持多个监听器各自设置过滤条件，让每个监听器只关注自己关心的设备。
- **权限申请**　按需向系统申请某个 USB 设备的访问权限。同一设备的待处理申请共用一次系统授权，结果在主线程回调。
- **设备通信**　支持接口声明与释放、设备配置切换，以及 Bulk、Control 和基于 `UsbRequest` 的 Bulk / Interrupt 传输。
- **存储访问**　监听系统可见的可移除存储卷，通过已授权的目录 URI 读写、复制、移动、导入和导出文件。

## 二、SDK 适用范围

| 项目             | 要求                        |
|------------------|-----------------------------|
| Min SDK          | 19（Android 4.4）           |
| JVM Target       | 1.8                         |
| 项目 Kotlin 版本 | 1.9.25                      |

## 三、集成方式

### 1. 添加 JitPack 仓库

根据 Gradle 版本或项目配置，在合适的位置添加仓库地址：

```groovy
maven { url 'https://jitpack.io' }
```

```kotlin
maven { url = uri("https://jitpack.io") }
```

### 2. 添加依赖

在 `build.gradle`（Module 级）中添加依赖：

```groovy
implementation 'com.github.starseaway:usb-butler:1.0'
```

```kotlin
implementation("com.github.starseaway:usb-butler:1.0")
```

### 3. 初始化

在 `Application.onCreate()` 中初始化。初始化保存应用和配置，各组件在首次使用时创建。

```kotlin
import android.app.Application
import com.xinyi.usbbutler.UsbButler

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        UsbButler.init(this)
    }
}
```

需要全局筛选设备或调整默认 Bulk 写入分块大小时，用 `UsbButler.builder()` 设置 `setDeviceFilter()` 或 `setTransferChunkSize()`，再调用 `UsbButler.init(this, config)`。

## 四、快速开始

### 1. 查询设备和监听插拔

`UsbButler.devices()` 获取当前设备列表，`findDevices(filter)` 追加本次查询条件。
设备监听也可以传入单独的过滤器，查询和监听都会应用初始化时的全局过滤规则。

```kotlin
import com.xinyi.usbbutler.monitor.event.UsbDeviceEvent
import com.xinyi.usbbutler.monitor.listener.UsbDeviceChangeListener

val deviceListener = UsbDeviceChangeListener { devices, events ->
    events.filterIsInstance<UsbDeviceEvent.Detached>().forEach { event ->
        closeConnection(event.device)
    }
    renderDevices(devices)
}

if (UsbButler.isUsbHostSupported()) {
    UsbButler.registerDeviceChangeListener(listener = deviceListener)
}

// 页面销毁时传入同一个监听器
UsbButler.unregisterDeviceChangeListener(deviceListener)
```

注册、注销和 `refreshDevices()` 都可以从任意线程调用。注册和刷新提交到主线程执行，后台发起的注销也在主线程完成。首次回调提供当前设备列表，后续回调同时提供最新列表和本次插拔事件。注销生效后，当前注册尚未执行的回调会被丢弃。最后一个监听器注销时，库会注销 USB 广播接收器。

需要处理广播注册或列表刷新失败时，可以在注册时传入 `onError`，错误在主线程回调。Android 设备不支持 USB Host 时，注册入口会同步抛出 `UsbException.HostNotSupported`。只需要立即读取设备列表时，可以同步调用 `devices()`。

### 2. 申请设备权限

业务决定何时申请权限。`requestPermission()` 和 `unregisterPermissionListener()` 可以从任意线程调用，授权结果在主线程交付。

```kotlin
import com.xinyi.usbbutler.models.UsbResult
import com.xinyi.usbbutler.permission.UsbPermissionListener

val permissionListener = UsbPermissionListener { device, result ->
    when (result) {
        is UsbResult.Success -> onDeviceAuthorized(device)
        is UsbResult.Failure -> showPermissionError(device, result.error)
    }
}

UsbButler.requestPermission(device, permissionListener)

// 页面销毁时取消该监听器的授权回调
UsbButler.unregisterPermissionListener(permissionListener)
```

同一个监听器可以接收多台设备的结果。每次回调携带申请对应的 USB 设备。

### 3. 打开连接并读取 Bulk 端点

确认授权后，在业务工作线程打开设备和执行读写。

根据设备协议选择接口和端点，下面的 `usbInterface` 和 `bulkInEndpoint` 是已选好的接口和 Bulk IN 端点。

```kotlin
UsbButler.open(device).use { connection ->
    connection.claimInterface(usbInterface)

    val buffer = ByteArray(bulkInEndpoint.maxPacketSize)
    val bytesRead = connection.transfer.bulk.read(
        endpoint = bulkInEndpoint,
        buffer = buffer,
        timeoutMillis = 1_000
    )
    onDataReceived(buffer.copyOf(bytesRead))
}
```

| 读写入口                       | 什么时候用                                                                                       |
|--------------------------------|--------------------------------------------------------------------------------------------------|
| `connection.transfer.bulk`     | 用来收发设备数据。一次要发的数据较多时，可以分块写入。设备会主动上报时，可以持续读取，按需停止。 |
| `connection.transfer.control`  | 用来查询设备状态、设置参数，或发送设备协议规定的控制命令。                                       |
| `connection.transfer.requests` | 用来在 Bulk 或 Interrupt 端点上提交一次传输请求。调用会等待结果，等待期间可以取消这次请求。      |

每次 `open(device)` 都会打开独立连接。

长时间使用时，由业务保存连接，并在用完或收到设备拔出事件时调用 `close()`。

Android 8.0 以下的 `UsbRequest` 使用系统无超时的 `requestWait()`。

### 4. 访问 U 盘目录

使用 `ACTION_OPEN_DOCUMENT_TREE` 让用户选取 U 盘目录。获得树 URI 后保存访问授权，在工作线程执行文件操作。

```kotlin
val tree = UsbButler.storage().persistTreePermission(treeUri)

tree.createDirectory("upgrade")
tree.write("upgrade/config.json", jsonBytes)
val bytes = tree.read("upgrade/config.json")
```

监听可移除存储卷时，通过 `storage().observeVolumes(listener)` 订阅，再调用 `storage().start()`。

用完关闭订阅句柄并调用 `storage().stop()`。

卷目录、容量和剩余空间取决于系统版本及实际访问权限。

`isMassStorageDevice(device)` 根据 USB 类别识别设备。

Android 公共 API 无法可靠地将 `UsbDevice` 与 `StorageVolume` 一一对应，目录读写以用户授予的树 URI 为准。

需要直接访问指定 U 盘时，先取得 USB 设备权限。从工作线程调用 `UsbButler.takeOverDrive(device)`，接管存储接口并打开首个可用的 FAT32 分区。文件路径相对于分区根目录，关闭会话会释放 U 盘。

```kotlin
UsbButler.takeOverDrive(device).use { drive ->
    drive.write("/UsbButler/read-write-demo.txt", textBytes)
    val content = drive.read("/UsbButler/read-write-demo.txt")
}
```

接管允许在必要时断开内核存储驱动，应先确认系统已停止读写该盘。库只在获取存储接口失败时重试，一次接管最多尝试 5 次，每次失败都先关闭本次连接。另一应用仍持有接口时，需要由该应用释放。需要保留内核驱动时，可以调用 `UsbButler.openDrive(device)`。 [Android USB 接口获取实现](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/jni/android_hardware_UsbDeviceConnection.cpp)

在示例应用中，给 USB 存储设备授权后点击「接管 U 盘」。成功后可打开「U 盘文件读写」弹窗。写入《世说新语》摘录时会覆盖固定路径中的同名示例文件。用完点击「释放 U 盘」，示例退到后台时也会释放。

#### U 盘文件系统兼容性

只要 Android 能挂载 U 盘，并且系统文件选择器允许授权盘中的目录，UsbButler 就可以通过 SAF 访问该目录。

能否写入取决于系统的挂载状态和用户授予的权限。

[Android 存储访问框架](https://developer.android.com/guide/topics/providers/document-provider)

| 文件系统      | 兼容性                                                                                                                        |
|---------------|-------------------------------------------------------------------------------------------------------------------------------|
| FAT32         | Android 可移除存储的常见格式。系统以 vfat 挂载后，可以通过已授权的目录访问。                                                  |
| exFAT         | 取决于设备的 Android 系统是否包含 exFAT 支持。系统成功挂载后，可以通过已授权的目录访问。                                      |
| NTFS、ext4 等 | AOSP 的公共存储卷默认挂载流程只处理 vfat 和 exFAT。其他格式能否使用，取决于设备厂商是否提供挂载支持，并向文件选择器开放目录。 |

[AOSP 公共存储卷挂载实现](https://android.googlesource.com/platform/system/vold/+/refs/heads/main/model/PublicVolume.cpp)

## 五、项目结构

| 模块                 | 用途                                             |
|----------------------|--------------------------------------------------|
| [`library`](library) | USB 设备发现、监听、授权、连接、读写和存储访问   |
| [`app`](app)         | 示例应用，演示设备列表、权限申请及打开和关闭连接 |

设备未接入、权限不足、连接失败和传输失败等操作错误可通过 `UsbException` 的对应类型处理。
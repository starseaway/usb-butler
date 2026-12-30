# UsbButler 安卓 USB 设备管理与通信库

<div align="center">
  <img src="usb-butler-logo.svg" width="500" alt="UsbButler 项目标识">
</div>

![Version](https://img.shields.io/badge/version-1.3.0-blue)
![License](https://img.shields.io/badge/license-Apache%202.0-green)
![API](https://img.shields.io/badge/API-19%2B-brightgreen)

> A place for every device to be heard.
>
> 让每个接入的设备，都有机会发声。

## 一、模块简介

UsbButler 是一个 Android USB 设备管理与通信库。

应用可以查询已接入的设备、监听插拔，在需要通信时申请访问权限并打开连接。

连接打开后，可通过 `connection.transfer` 与设备收发数据。

**U 盘直接读写仅支持 FAT32。** 取得 USB 设备权限后，
可以通过 `UsbButler.takeOverDrive(device)` 读写指定 U 盘上的固定路径。

需要由用户选择目录时，可以通过 `UsbButler.storage()` 访问系统文件选择器授权的目录。
这种方式支持的文件系统由 Android 设备决定，见 [U 盘文件系统兼容性](#u-盘文件系统兼容性)。

### 核心能力

- **设备发现**　检查 USB Host 支持情况，按 VID、PID、设备类别或接口类别筛选设备，读取设备、接口和端点描述。
- **插拔监听**　返回初始设备列表及后续插拔变化，支持多个监听器各自设置过滤条件，让每个监听器只关注自己关心的设备。
- **权限申请**　按需向系统申请某个 USB 设备的访问权限。同一设备的待处理申请共用一次系统授权，结果在主线程回调。
- **设备通信**　支持接口声明与释放、设备配置切换，以及 Bulk、Control 和基于 `UsbRequest` 的 Bulk / Interrupt 传输。
- **存储访问**　支持 FAT32 目录查询、分块读写、传输进度和取消，也可以监听可移除存储卷，通过系统授权的目录读写、复制、移动、导入和导出文件。

### 示例工程（1.3.0）

[下载已签名的示例 APK（1.1.0）](app/release/app-release.apk?raw=true)

示例展示了接管 FAT32 U 盘、写入《世说新语》摘录并读回文本的过程。

<p align="center">
  <a href="readme/img/step_2.png"><img src="readme/img/step_2.png" width="220" alt="接管成功后显示文件读写和释放 U 盘按钮"></a>
  <a href="readme/img/step_5.png"><img src="readme/img/step_5.png" width="220" alt="从 U 盘读回《世说新语》摘录"></a>
</p>

<details>
<summary>查看更多操作截图</summary>

<p align="center">
  <a href="readme/img/step_1.png"><img src="readme/img/step_1.png" width="180" alt="授予 USB 访问权限后可接管 U 盘"></a>
  <a href="readme/img/step_3.png"><img src="readme/img/step_3.png" width="180" alt="打开文件读写弹窗，可写入或读取文本"></a>
</p>

<p align="center">
  <a href="readme/img/step_4.png"><img src="readme/img/step_4.png" width="180" alt="写入完成后显示写入的字节数"></a>
  <a href="readme/img/step_6.png"><img src="readme/img/step_6.png" width="180" alt="在读回的文本中滚动查看《世说新语》摘录"></a>
</p>

</details>

## 二、SDK 适用范围

| 项目             | 要求              |
|------------------|-------------------|
| Min SDK          | 19（Android 4.4） |
| JVM Target       | 1.8               |
| 项目 Kotlin 版本 | 1.9.25            |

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
implementation 'com.github.starseaway:usb-butler:1.3.0'
```

```kotlin
implementation("com.github.starseaway:usb-butler:1.3.0")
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

需要全局筛选设备或调整默认 Bulk 写入分块大小时，用 `UsbButler.builder()`
设置 `setDeviceFilter()` 或 `setTransferChunkSize()`， 再调用 `UsbButler.init(this, config)`。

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

首次回调提供当前设备列表，后续回调同时提供最新列表和本次插拔事件。

注销生效后，当前注册尚未执行的回调会被丢弃。
最后一个监听器注销时，库会注销 USB 广播接收器。

需要处理广播注册或列表刷新失败时，可以在注册时传入 `onError`，错误在主线程回调。
Android 设备不支持 USB Host 时，注册入口会同步抛出 `UsbException.HostNotSupported`。
只需要立即读取设备列表时，可以同步调用 `devices()`。

### 2. 申请设备权限

业务决定何时申请权限。

`requestPermission()` 和 `unregisterPermissionListener()` 可以从任意线程调用， 授权结果在主线程交付。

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

根据设备协议选择接口和端点。

下面的 `usbInterface` 和 `bulkInEndpoint` 是已选好的接口和 Bulk IN 端点。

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

| 读写入口                       | 什么时候用                                        |
|--------------------------------|---------------------------------------------------|
| `connection.transfer.bulk`     | 收发设备数据，支持分块写入和可停止的持续读取。    |
| `connection.transfer.control`  | 查询设备状态、设置参数或发送控制命令。            |
| `connection.transfer.requests` | 提交一次 Bulk 或 Interrupt 传输，等待期间可取消。 |

每次 `open(device)` 都会打开独立连接。

长时间使用时，由业务保存连接，并在用完或收到设备拔出事件时调用 `close()`。

Android 8.0 以下的 `UsbRequest` 使用系统无超时的 `requestWait()`。

### 4. 读写 U 盘文件

#### 直接读写指定 U 盘（仅 FAT32）

`UsbButler.isMassStorageDevice(device)` 仅检查设备或接口是否声明了大容量存储类别。
打开存储会话时，库会检查存储接口及其端点，并识别 FAT32 分区。

取得 USB 设备权限后，在工作线程调用 `UsbButler.takeOverDrive(device)`，
接管 U 盘并访问首个可用的 FAT32 分区。`UsbButler.openDrive(device)` 同样仅支持 FAT32。

直接读写时，应用可以指定分区根目录下的固定路径，用户无需手动选择目录。

```kotlin
UsbButler.takeOverDrive(device).use { drive ->
    val path = "/UsbButler/read-write-demo.txt"
    drive.write(path, textBytes)
    val content = drive.read(path)
}
```

写入时会自动创建缺失的父目录并覆盖同名文件。
离开 `use` 代码块时，库会关闭会话并释放存储接口。

##### 查询文件和目录

`exists(path)` 检查路径是否存在，`find(path)` 返回文件或目录信息，路径不存在时返回 `null`。
`list()` 列出根目录，`list(path)` 列出指定目录下的直接子项。

```kotlin
UsbButler.takeOverDrive(device).use { drive ->
    val files = drive.list("reports").filterNot { it.isDirectory }
    files.forEach { file ->
        println("${file.path} (${file.size} bytes)")
    }
}
```

`UsbFileInfo` 包含名称、路径、字节数、目录标识和最后修改时间。关闭会话后仍可使用这些信息。

##### 分块读写与取消

大文件通过流分块传输，每块最多 64 KiB。调用方负责关闭传入的流。

```kotlin
val signal = CancellationSignal()

UsbButler.takeOverDrive(device).use { drive ->
    target.outputStream().buffered().use { output ->
        drive.read("reports/data.csv", output, signal) { progress ->
            onReadProgress(progress.bytesCopied, progress.totalBytes)
        }
    }
}
```

写入时传入要复制的字节数，字节数组和输入流均支持进度回调。

```kotlin
UsbButler.takeOverDrive(device).use { drive ->
    source.inputStream().use { input ->
        drive.write("reports/data.csv", input, input.channel.size()) { progress ->
            onWriteProgress(progress.bytesCopied, progress.totalBytes)
        }
    }
}
```

- **进度**　在工作线程按实际传输字节数回调。读取在目标流刷新后通知完成，写入在 U 盘文件关闭后通知完成。
- **取消**　在进度回调参数前传入 `android.os.CancellationSignal`，取消按钮调用 `signal.cancel()`。传输在分块边界抛出 `OperationCanceledException`，每次任务使用新的信号。
- **中断处理**　读取时建议先保存到本地临时文件，成功后再改名。写入取消或失败时，框架会尝试删除本次新建的文件。覆盖同名文件时可能留下已写入的部分内容。

##### 接管与释放

接管前请确认系统已停止读写该盘。接管允许在必要时断开内核存储驱动。

库只在获取存储接口失败时重试，一次接管最多尝试 5 次，每次失败都先关闭本次连接。
另一应用仍持有接口时，需要由该应用释放。

需要保留内核驱动时，可以调用 `UsbButler.openDrive(device)`。

[Android USB 接口获取实现](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/jni/android_hardware_UsbDeviceConnection.cpp)

在示例应用中，点击「接管存储」成功后，再点击「文件读写」打开弹窗，
即可将《世说新语》摘录写入固定路径，或读取已写入的文本。

再次写入会覆盖同名文件。

用完后，点击「释放存储」。应用退到后台时也会自动释放。
旧版示例中的「接管 U 盘」和「释放 U 盘」分别对应「接管存储」和「释放存储」。

#### 访问用户授权的目录

使用 `ACTION_OPEN_DOCUMENT_TREE` 让用户选取 U 盘目录。
获得目录 URI 后保存访问授权，在工作线程执行文件操作。

```kotlin
val tree = UsbButler.storage().persistTreePermission(treeUri)

tree.createDirectory("upgrade")
tree.write("upgrade/config.json", jsonBytes)
val bytes = tree.read("upgrade/config.json")
```

通过 `storage().observeVolumes(listener)` 订阅可移除存储卷，再调用 `storage().start()` 开始监听。
用完关闭订阅句柄并调用 `storage().stop()`。

卷目录、容量和剩余空间取决于系统版本及实际访问权限。

目录读写以用户授予的目录 URI 为准。

#### U 盘文件系统兼容性

**直接读写仅支持 FAT32 分区**，并要求设备提供 SCSI Bulk-Only Transport 存储接口。
exFAT、NTFS、ext4 等格式请通过下方的系统目录授权方式访问，前提是设备支持该格式。

**系统目录授权（SAF）** 由 Android 挂载并解析文件系统。
系统需要能挂载 U 盘并在文件选择器中开放目录，写入还需要获得相应权限。

[Android 存储访问框架](https://developer.android.com/guide/topics/providers/document-provider)

| 文件系统      | 通过 SAF 访问的条件                            |
|---------------|------------------------------------------------|
| FAT32         | 系统可以用 vfat 挂载并开放目录。               |
| exFAT         | 设备的 Android 系统支持 exFAT 挂载并开放目录。 |
| NTFS、ext4 等 | 设备厂商支持挂载并向文件选择器开放目录。       |

AOSP 的公共存储卷默认挂载流程只处理 vfat 和 exFAT。

[AOSP 公共存储卷挂载实现](https://android.googlesource.com/platform/system/vold/+/refs/heads/main/model/PublicVolume.cpp)

## 五、项目结构

| 模块                 | 用途                                                      |
|----------------------|-----------------------------------------------------------|
| [`library`](library) | USB 设备发现、监听、授权、连接、读写和存储访问            |
| [`app`](app)         | 示例应用，演示设备列表、权限申请、设备连接和 U 盘文件读写 |

设备未接入、权限不足、连接失败和传输失败等操作错误可通过 `UsbException` 的对应类型处理。
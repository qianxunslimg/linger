# 感录 (Ganlu)

面向 **免 Root Android**（目标设备：iQOO 13 / OriginOS）的个人传感器控制与本地事件黑匣子。  
零第三方 SDK 依赖、零云端上传、100% 本地 SQLite 离线存储。

## V1 核心能力（全部免 Root）

- **低功耗智能 1 分钟定位**
  - 默认挂载系统 `PASSIVE_PROVIDER` 零耗电白嫖其他 App 定位
  - 支持 Wi-Fi 锚定零耗电跳过 GPS、硬件计步器静止门控跳过 GPS
  - 主动拉取定位强制 **5 秒超时熔断**，避免室内/地铁搜星死磕掉电
- **蓝牙全天候连断记录**：监听 `ACL_CONNECTED` / `ACL_DISCONNECTED` 事件，零轮询记录设备名与 MAC
- **Wi-Fi / 电池 / 亮屏解锁记录**：记录 Wi-Fi 切换、插拔充电器、电量温度曲线与亮屏解锁
- **气压计追踪**：基于气压突变阈值（默认 `0.35 hPa ≈ 3m`）捕捉进出地下地铁站与电梯上下楼
- **通知历史收录**：通过标准 `NotificationListenerService` 本地收录全部普通通知（自动解析中文 App 名称、抓取完整长文本、过滤常驻进度条），再也不怕一闪而过或误划掉找不到
- **硬件红外发射台**：通过 `ConsumerIrManager` 发射 38kHz NEC 码与自定义微秒脉冲序列
- **本地时间轴与导出**：按天浏览、按传感器分类筛选，支持一键导出当日 JSON

## 编译与安装

```bash
# 1. 本地 Docker 编译 APK（纯 Android SDK，约 10 秒出包）
make build

# 2. USB 安装到 iQOO 13（开启 USB 调试后）
make install-usb
make launch-usb
```

也可直接 push 到 GitHub，通过 `.github/workflows/build-apk.yml` 自动打包并发布到 Releases。

## iQOO 13 保活建议（免 Root）

1. 在 App 首页授予基础权限、始终允许后台定位、通知读取权限（用于地铁刷卡通知）与忽略电池优化；
2. 在 OriginOS 电池设置中将 **感录** 设为「允许高耗电 / 后台不限制」。

# 感录 (Ganlu)

面向 **免 Root Android** 的个人足迹、通知防漏收件箱与设备控制台（Kotlin + Jetpack Compose + Material 3）。  
所有定位、通知、蓝牙与传感器记录 100% 存储在本地 SQLite，绝不上传云端。

## 核心能力（全部免 Root）

- **足迹**：自适应浅/暗色高德街道底图（本地 WGS-84 → GCJ-02 纠偏，免申请 Key）+ 自动聚合「停留区域 / 移动路段」
- **通知收件箱**：本地收录所有普通通知（展示真实 App 图标、抓取完整长文本、过滤常驻进度条），支持关键词搜索、按 App 分组、验证码一键复制与 App 屏蔽名单
- **设备掌控**：电池温控与 24h 亮屏分布色带、蓝牙连接时段记录，以及底部抽屉形态的「红外遥控」与「实时物理传感器」
- **低功耗采样策略**：默认被动定位零耗电白嫖 + Wi-Fi 锚定跳过 GPS + 计步静止门控 + 主动定位 5 秒超时熔断

## 编译与安装

```bash
# 1. 本地 Docker 编译 Release APK（JDK 17 + Android 34 + Gradle 8.7）
make build

# 2. 通过 USB adb 安装到 Android 手机（开启 USB 调试后）
make install-usb
make launch-usb
```

也可直接 push 到 GitHub，通过 `.github/workflows/build-apk.yml` 自动打包并发布到 Releases。

## 后台保活建议（通用免 Root Android）

1. 在右上角「设置」中开启基础权限、后台定位、通知使用权与忽略电池优化；
2. 在系统电池管理中将 **感录** 设为「允许后台高耗电 / 不限制后台活动」。

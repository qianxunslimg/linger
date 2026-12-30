<div align="center">

<img src="assets/logo.svg" alt="Linger Logo" width="76" height="76" />

# Linger

**💧 那些一闪而过的通知、不想点「已读」的消息、以及每天走过的路——**<br/>
**替你安静地多停留一会儿。100% 留在手机本地，零云端、零广告、几乎零耗电。**

[![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](https://www.android.com/)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/compose)
[![Build APK](https://github.com/qianxunslimg/linger/actions/workflows/build-apk.yml/badge.svg)](https://github.com/qianxunslimg/linger/actions/workflows/build-apk.yml)
[![Release](https://img.shields.io/github/v/release/qianxunslimg/linger?color=10B981)](https://github.com/qianxunslimg/linger/releases)
[![License: MIT](https://img.shields.io/badge/License-MIT-10B981)](LICENSE)

[🤔 痛点与解法](#why) • [✨ 核心体验](#features) • [🔋 为什么几乎不掉电](#battery) • [⚙️ 架构一览](#arch) • [🚀 安装与编译](#quickstart)

</div>

---

<a id="why"></a>
## 🤔 为什么做 Linger？

每天掏出手机，你是不是也遇到过这些令人血压飙升的瞬间：

- 🫠 **手滑清掉一条重要通知**，连刚才到底是哪个 App 弹的、验证码是啥都再也找不回来；
- 🫣 **工作软件有人发来消息**，想先瞄一眼急不急，但点进去就会亮起刺眼的「已读」，或者对方两分钟后撤回让你抓耳挠腮；
- 🗺️ **想知道自己今天去了哪、耳机连了多久、几点回的家**，却不想把全天 GPS 和生活规律免费上交给商业云端 App；
- 🪫 **装了后台记录工具又怕续航尿崩**，或者顶着个甩不掉的丑陋常驻图标挂在状态栏。

**Linger（萦绕 / 停留）** 就是为这些真实痛点写的——**纯原生 Android + 本地 SQLite**，像一颗清晨凝结的水滴，安静待在后台，把转瞬即逝的一切留在你自己手里。

| 日常痛点 | 😭 以前怎么忍 | 💧 用上 Linger 之后 |
| :--- | :--- | :--- |
| **💬 工作消息不想点已读** | 锁屏眯着眼看一行被截断的预览，连续来三条就被顶掉 | **无痕对话气泡流**：按联系人/群自动聚合多条消息，正序读完不触发已读、对方撤回也留底 |
| **🔔 手滑划掉通知 / 找验证码** | 划完就彻底消失，重发验证码还得等 60 秒 | **本地通知收件箱**：带真实 App 图标、24h 滑动筛选、全局关键词秒搜、验证码一键复制 |
| **📍 全天轨迹与连接史** | 商业 App 要注册上传云端，开 GPS 还狂掉电 | **Wi-Fi 锚定 + 静止门控 + 5 秒熔断**：室内实测每小时仅 ~`0.27 mAh`，纯本地高德地图双指回看 |
| **🥷 存在感与控制权** | 甩不掉状态栏图标、多任务卡片容易误划清后台 | 支持 **隐藏自身通知（零顶部图标）** + **最近任务隐身** + 内置 **本机自耗电估算** + 红外遥控 & 实时传感器 |

---

<a id="features"></a>
## ✨ 三个页面，清清爽爽

Linger 拒绝把几十个调试开关堆满首页，只留 **3 个纯粹的主页面**（采用纯黑 OLED 暗色 / 柔和浅色自适应主题 + 悬浮胶囊底栏）：

1. **🧭 足迹（Footprints）**
   - 内嵌自适应浅/暗色高德街道底图（纯本地 WGS-84 → GCJ-02 纠偏，**免申请 SDK Key、零坐标上传**），支持双指捏合缩放与双击放大；
   - **24h 三轨交互时间带**（定位 / Wi-Fi / 蓝牙）：手指左右滑动即可按时间回看当下所处位置与连接设备，点击可一键跳高德地图 App。
2. **🔔 通知收件箱（Notifications）**
   - 完整解析 `MessagingStyle`（`EXTRA_MESSAGES`）、`InboxStyle`（`EXTRA_TEXT_LINES`）与 `EXTRA_BIG_TEXT`，连发多条被通知栏覆盖也能逐条入库；
   - 支持 **「时间线 / 无痕对话 / 按应用 / 验证码」** 四种视图，长按即可复制，随时将聒噪 App 加入免收录名单；
   - 监听断开自动检测 + 组件强制重绑（`forceRebind`）+ 重连自动捞取通知栏积压未读。
3. **📱 设备（Device）**
   - **电池与 24h 屏幕活动分布**：不再用满屏“亮屏/熄屏”流水账刷屏；
   - **Linger 今日耗电（本机估算）**：基于 `Process.getElapsedCpuTime()` 与主动定位耗时实时估算 `mAh` 与整机占比，心里有底；
   - **今日连接**（Wi-Fi / 蓝牙时段明细）+ 原生底部抽屉形态的 **红外遥控发射台**（38kHz NEC / 自定义微秒脉冲）与 **实时物理传感器探针**（磁力计 / 光照 / 加速度 / 计步 / 气压海拔）。

---

<a id="battery"></a>
## 🔋 为什么敢说“几乎不掉电”？

很多定位 App 耗电严重，是因为在室内/地铁搜不到卫星还一直唤醒 CPU 空转。Linger 采用 4 层低功耗策略：

1. **被动白嫖优先（`PASSIVE_PROVIDER`）**：别的 App 刚定过位，直接零耗电复抄一份；
2. **Wi-Fi 锚定零搜星**：检测到连着 Wi-Fi（在家/在公司），直接跳过主动 GPS；
3. **硬件计步静止门控**：协处理器判定你没在走动，自动休眠跳过本轮采点；
4. **5 秒硬熔断**：真的出门移动触发主动定位时，最多等待 5 秒就立刻释放定位硬件，绝不在地下地铁里死磕。

> 📊 **真机实测参考**（`adb shell dumpsys batterystats`）：室内挂后台运行 **2 小时 21 分钟**，后台服务仅耗电 **`0.64 mAh`**（每小时约 `0.27 mAh`，全天待机不到 **0.3%** 电量）。

---

<a id="arch"></a>
## ⚙️ 架构与隐私边界

```mermaid
flowchart LR
    SYS["📱 Android 系统"] -->|"NotificationListenerService"| NL["🔔 通知收录引擎<br/>MessagingStyle / InboxStyle 逐条拆解"]
    SYS -->|"Passive + 5s熔断 + Wi-Fi/BT/Sensor"| MS["🛰️ 低功耗后台引擎<br/>Wi-Fi锚定 · 静止门控 · 自耗电追踪"]

    NL --> DB[("🗄️ 本地 SQLite<br/>100% 离线留存")]
    MS --> DB

    DB --> UI["🎨 Jetpack Compose · Material 3<br/>足迹地图 · 无痕对话 · 设备与耗电"]
    UI -.->|"仅按网格号拉取公开底图瓦片"| MAP["🗺️ 高德街道瓦片<br/>本地 GCJ-02 纠偏"]
```

- **100% 本地优先**：无后端服务器、无账号登录、无任何统计埋点 SDK，随时可在「设置」中一键导出当日 JSON 或清空本地库。
- **权限克制透明**：无需 Root，全部走标准 Android API；甚至可以把系统里 Linger 自身的「允许通知」关掉，实现**顶部零状态栏图标**，同时完全不影响收录其他 App 的通知。

---

<a id="quickstart"></a>
## 🚀 安装与本地编译

### 方式一：直接下载安装
前往 [GitHub Releases](https://github.com/qianxunslimg/linger/releases) 下载最新签名 APK 安装到 Android 8.0+ 手机即可。

### 方式二：本地一行编译（零宿主机 SDK 污染）
只需要 Docker，自动拉起内置 JDK 17 + Android 34 SDK + Gradle 8.7 的编译镜像：

```bash
git clone https://github.com/qianxunslimg/linger.git
cd linger

# 编译签名 Release APK（输出至 dist/ganlu.apk）
make build

# 通过 USB 或无线 ADB 安装并启动
make install-usb
make launch-usb
```

> **使用小贴士**：
> - 首次打开后，点右上角「设置」开启定位、通知使用权与忽略电池优化；
> - 若不想看到顶部状态栏图标，在「设置 → 关闭 Linger 自身通知」里直接关掉「允许通知」即可，**不影响监听其他应用的通知**；
> - 想把 Linger 藏出多任务卡片防误清，开启「设置 → 从最近任务隐藏」。

---

## 📄 License

[MIT](LICENSE) © [qianxunslimg](https://github.com/qianxunslimg)

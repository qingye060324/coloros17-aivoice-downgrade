# ColorOS 17 AI 语音摘记 16.3.10 降级方案

> 在 ColorOS 17 / Android 17 上，新版「AI 语音摘记」（`17.1.30`）新增了 **120 分钟时长限制**。本仓库提供一套经过实测验证的无痛降级方案，通过 **KSU/SukiSU 系统级 `priv-app` 挂载 + 极简 LSPosed 签名权限修复模块**，将应用稳定降级回 `16.3.10` 并彻底解决「服务暂不可用」报错。

**实测环境**：一加 15T (`PLZ110`) · ColorOS 17 (Android 17 / SDK 37) · KernelSU / SukiSU · Hybrid Mount v6.2.6 · Zygisk Next · LSPosed v2.2.3 (7982)

---

## 免责声明

本仓库**不包含、不分发**任何厂商原版 APK 或 `.so` 文件，请自行准备 `AI 语音摘记 16.3.10`（包名 `com.coloros.accessibilityassistant`，`versionCode=1603010`）安装包。一切操作仅用于个人已 Root 设备的本地兼容性恢复。

---

## 为什么常规降级和核心破解会失败？

在 ColorOS 17 上直接降级 `AI 语音摘记 16.3.10` 会遇到三层限制：

### 1. 平台证书换代 → 纯 `signature` 权限丢失（「服务暂不可用」）
- `16.3.10` 使用 **2020 年旧 Oplus 平台证书**（SHA-256 `FC98DAE6...A904386`）。
- ColorOS 17 系统及自带 `17.1.30` 使用 **2025 年新 Oplus 平台证书**（SHA-256 `E4980240...100BF9E`）。
- 即便使用 `pm install -r -d` 或 LuckyTool 核心破解（含「安装时始终使用已装 APP 的签名」），Android 17 上仍无法保留新平台签名。
- 缺少 `com.oplus.permission.safe.AUTHENTICATE` 等 **9 项纯 `signature` 权限**时，调用 `com.oplus.aiunit.AIUnitProvider` 会直接报错 `Permission Denial`，界面提示 **「服务暂不可用」**。

### 2. `priv-app` 挂载要求：`.so` 解压 + 30 项特权白名单
- `16.3.10` 声明了 `extractNativeLibs=true`，挂载到 `/product/priv-app/ColorAccessibilityAssistant/` 时**必须**把 `lib/arm64-v8a/*.so` 解压到 `lib/arm64/`。
- 系统开启了 `ro.control_privapp_permissions=enforce`，必须提供完整的 `privapp-permissions-aivoice.xml` 放行全部 **30 项 `privileged` 权限**。

### 3. Hybrid Mount 命名空间卸载问题
- 若使用 `hybrid-mount` 且 `disable_umount = false`，默认的 `overlay` 模式会被 KernelSU `try-umount` 在非 Root 应用进程内卸载，导致启动报 `ENOENT` / `ClassNotFoundException`。
- 需要为 `aivoice_16310` 单独指定 `default_mode = "vfs"`。

---

## 仓库结构

```text
.
├── ksu-module/                 # KSU / SukiSU / Magisk 刷入模板（不含原版 APK）
│   ├── customize.sh            # 自动查找 /sdcard/Download 中的 16.3.10 APK 并解压 .so
│   ├── module.prop
│   ├── META-INF/...            # 兼容 Magisk 刷入
│   └── system/product/
│       ├── app/ColorAccessibilityAssistant/.replace
│       └── etc/permissions/privapp-permissions-aivoice.xml
├── lsposed-module/             # 极简 LSPosed 签名权限修复模块（源码 + 编译脚本）
│   ├── AndroidManifest.xml
│   ├── assets/xposed_init
│   ├── res/values/arrays.xml
│   ├── src/com/antigravity/aivoicesigfix/Hook.java
│   ├── stubs/                  # 编译期 Xposed stub（不会打入 dex）
│   └── build.py
└── scripts/
    └── pack_ksu_module.py      # PC 端打包脚本（可选把 APK 预打包进 zip）
```

---

## 使用步骤

> 两个模块缺一不可：**KSU 模块**负责替换版本并授予 30 项特权权限；**LSPosed 模块**负责放行 9 项跨证书纯 `signature` 权限。

### 1. 准备安装包
将 `AI 语音摘记_16.3.10.apk` 放到手机 `/sdcard/Download/` 目录（也可重命名为 `ColorAccessibilityAssistant.apk`）。

### 2. 刷入 KSU / SukiSU 模块
- 从 [Releases](../../releases) 下载 `aivoice_16310-ksu-template-v1.0.0.zip`（或用 `scripts/pack_ksu_module.py` 在电脑上预打包进 APK）。
- 在 KernelSU / SukiSU / APatch / Magisk 中刷入（先不要急着重启）。
- 刷入脚本 `customize.sh` 会自动找到 Download 目录下的 `16.3.10` APK、复制并解压 `lib/arm64-v8a/*.so`，并设置权限和 SELinux 上下文 `u:object_r:system_file:s0`。

### 3. 配置 Hybrid Mount VFS（如使用 Hybrid Mount）
如果你装了 `hybrid-mount` 且 `disable_umount = false`，编辑 `/data/adb/hybrid-mount/config.toml`，在末尾追加：

```toml
[rules.aivoice_16310]
default_mode = "vfs"
```

### 4. 安装并启用 LSPosed 模块
- 从 [Releases](../../releases) 下载并安装 `aivoicesigfix-v1.0.0.apk`（也可自行运行 `python lsposed-module/build.py` 编译）。
- 打开 **LSPosed 管理器** → 模块 → 启用 **AI语音摘记签名权限修复**。
- 确认作用域仅勾选 **系统框架**（`system` / `android`）。

### 5. 重启并验证
重启手机后，可用 `adb shell` 验证：

```bash
# 检查权限是否已拿到 54/54（安装权限）
adb shell dumpsys package com.coloros.accessibilityassistant | grep -E 'versionName=|codePath=|safe\.AUTHENTICATE|INTERNAL_SYSTEM_WINDOW|STATUS_BAR_SERVICE|SYSTEM_ALERT_WINDOW'

# 检查 LSPosed 日志是否成功挂载 Hook
adb shell su -c "grep -i AiVoiceSigFix /data/adb/lspd/log/modules_*.log | tail -n 5"
```

正常情况下日志会输出：
```text
AiVoiceSigFix: hooked hookShouldGrantPermissionBySignature count=1
```
且 `com.oplus.permission.safe.AUTHENTICATE: granted=true`，打开 AI 语音摘记即可正常使用。

---

## 源码说明与安全性

[`Hook.java`](lsposed-module/src/com/antigravity/aivoicesigfix/Hook.java) 仅 ~50 行代码，逻辑非常克制：
- 只在 `system` / `android` 进程生效。
- Hook `com.android.server.pm.permission.PermissionManagerServiceExtImpl.hookShouldGrantPermissionBySignature`。
- 仅当目标包名**严格等于** `com.coloros.accessibilityassistant` 时返回 `true`，对系统和其他应用零影响。
- 全程 `try/catch (Throwable)` 包裹，防止任何异常导致 `system_server` 崩溃或卡米。
- **无需**开启核心破解的「安装时始终使用已装 APP 的签名」等危险开关。

---

## 自行编译与打包

```bash
# 编译 LSPosed 模块（需要 JDK 11+ 与 Android SDK build-tools）
python lsposed-module/build.py

# 生成不含 APK 的 KSU 模板包
python scripts/pack_ksu_module.py --template-only --out dist/aivoice_16310-ksu-template.zip

# 或在电脑端直接把 16.3.10 APK 预打包进 zip
python scripts/pack_ksu_module.py --apk "path/to/AI 语音摘记_16.3.10.apk" --out dist/aivoice_16310-ksu.zip
```

---

## 卸载与注意事项

- **关闭自动更新**：请在软件商店 / 系统组件更新中忽略「AI 语音摘记」，避免被覆盖回 `17.x`。
- **完整恢复原版**：在 KSU/SukiSU 中卸载 `aivoice_16310`，并卸载/停用 `AI语音摘记签名权限修复` 模块，重启即可恢复系统自带的 `17.1.30`。

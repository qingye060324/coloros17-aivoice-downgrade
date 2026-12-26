# ColorOS 17 AI 语音摘记 16.3.10 单模块降级方案

> 在 ColorOS 17 / Android 17 上，新版「AI 语音摘记」（`17.1.30`）新增了 **120 分钟时长限制**。
>
> **v2.0 起仅需 1 个 16.8 KB 的 LSPosed 模块**：直接把 `16.3.10` 覆盖安装到 `/data/app` 即可，**无需 KSU/SukiSU 模块、无需 Hybrid Mount VFS 配置、无需解压 `.so`、无需开启核心破解**，重启不回退、彻底解决「服务暂不可用」。

**实测环境**：一加 15T (`PLZ110`) · ColorOS 17 (Android 17 / SDK 37) · LSPosed v2.2.3 (7982)

---

## 免责声明

本仓库**不包含、不分发**任何厂商原版 APK 或 `.so` 文件，请自行准备 `AI 语音摘记 16.3.10`（包名 `com.coloros.accessibilityassistant`，`versionCode=1603010`）安装包。一切操作仅用于个人已 Root 设备的本地兼容性恢复。

---

## 使用步骤（v2.0 推荐，仅 3 步）

1. **安装并启用 LSPosed 模块**
   - 从 [Releases](../../releases) 下载并安装 `aivoicesigfix-v2.0.0.apk`（也可自行运行 `python lsposed-module/build.py` 编译）。
   - 打开 **LSPosed 管理器** → 模块 → 启用 **AI语音摘记签名权限修复**，确认作用域仅勾选 **系统框架**（`system` / `android`）。
   - **重启一次**让模块生效。
2. **直接安装 `16.3.10` APK**
   - 直接在手机上覆盖安装自行准备的 `AI 语音摘记_16.3.10.apk`，或使用命令：
     ```bash
     adb install -r -d "AI 语音摘记_16.3.10.apk"
     ```
   - 无需开启核心破解，安装后应用会以 `SYSTEM + UPDATED_SYSTEM_APP` 状态运行在 `/data/app`。
3. **验证与日常使用**
   - 打开 AI 语音摘记即可正常使用（重启不会回退至 `17.1.30`）。
   - 记得在软件商店 / 系统组件更新中忽略「AI 语音摘记」，避免被自动更新回 `17.x`。

### 命令行快速验证

```bash
# 检查 active 版本与关键权限（应显示 16.3.10、/data/app、safe.AUTHENTICATE: granted=true）
adb shell dumpsys package com.coloros.accessibilityassistant | awk '/Hidden system packages:/{exit} {print}' | grep -E 'codePath=|versionName=|flags=\[|safe\.AUTHENTICATE|INTERNAL_SYSTEM_WINDOW|STATUS_BAR_SERVICE|SYSTEM_ALERT_WINDOW'

# 检查 LSPosed Hook 状态（应看到 7 项 Hook 全部 count>=1）
adb shell su -c "grep -i AiVoiceSigFix /data/adb/lspd/log/modules_*.log | tail -n 5"
```

---

## 原理解析（为什么单 LSPosed 模块就能搞定？）

ColorOS 17 上 `16.3.10`（2020 Oplus 平台证书）与系统自带 `17.1.30`（2025 新平台证书）证书不同，且 `versionCode` 更低。[`Hook.java`](lsposed-module/src/com/antigravity/aivoicesigfix/Hook.java) 仅在 `system` / `android` 进程内针对 `com.coloros.accessibilityassistant` 精准放行了 4 道校验：

1. **安装期降级与签名校验放行**
   - Hook `PackageManagerServiceUtils` 的 `checkDowngrade`、`verifySignatures`、`matchSignatureInSystem`，无需全局核心破解即可直接 `pm install -r -d`。
2. **开机扫描防回退**
   - Hook `InstallPackageHelper#scanPackageForInitLI`：仅当检测到已存在 `disabledPs != null`（即 `/data/app` 中有覆盖安装）时，在扫描 `/product/app/ColorAccessibilityAssistant` 期间临时将 `getLongVersionCode()` 视作 `0L`，防止重启后系统判定原厂 `17.1.30` 版本更高而抹回。
3. **开机扫描 `/data/app` 签名校验放行**
   - Hook `PackageManagerServiceExtImpl#skipSigCheckWhenDataToSystemInAddForInitLI`，允许不同证书的 `/data/app` 更新包覆盖系统包。
4. **跨证书权限放行（修复「服务暂不可用」）**
   - Hook `PermissionManagerServiceExtImpl#hookShouldGrantPermissionBySignature` 放行 `com.oplus.permission.safe.AUTHENTICATE` 等 **9 项纯 `signature` 权限**（解决调用 `com.oplus.aiunit.AIUnitProvider` 报 `Permission Denial`）。
   - Hook `AppIdPermissionPolicy#shouldGrantPrivilegedOrOemPermission` 放行 `privileged` / OEM 权限兜底，使安装权限完整达到 **`54/54`**（与原厂 `17.1.30` 一致）。

> **安全性说明**：全部 7 个 Hook 均严格限定包名 `com.coloros.accessibilityassistant`，且全程 `try/catch (Throwable)` 包裹，对其他应用与系统无影响；仅在 `disabledPs != null` 时才隐藏原厂 `versionCode`，卸载更新时不会产生异常版本号。

---

## 卸载与恢复原版

1. 在系统「应用管理 → AI 语音摘记」中点击 **卸载更新**（或 `adb shell pm uninstall com.coloros.accessibilityassistant`）。
2. 在 LSPosed 管理器中停用并卸载 **AI语音摘记签名权限修复**。
3. 重启即可完全恢复系统自带 `17.1.30`。

---

## 仓库结构与自行编译

```text
.
├── lsposed-module/             # v2.0 独立 LSPosed 模块（源码 + 编译脚本）
│   ├── AndroidManifest.xml
│   ├── assets/xposed_init
│   ├── res/values/arrays.xml
│   ├── src/com/antigravity/aivoicesigfix/Hook.java
│   ├── stubs/                  # 编译期 Xposed stub（不会打入 dex）
│   └── build.py
├── ksu-module/                 # [旧版 v1.0 备选] KSU / SukiSU / Magisk 挂载模板
└── scripts/
    └── pack_ksu_module.py      # [旧版 v1.0 备选] KSU 模板打包脚本
```

```bash
# 编译 LSPosed 模块（需要 JDK 11+ 与 Android SDK build-tools）
python lsposed-module/build.py

# 使用已有签名密钥原地升级编译（可选，密码 android / 别名 key0）
python lsposed-module/build.py --ks path/to/debug.jks
```

> **关于旧版 v1.0**：早期版本采用「KSU `priv-app` 挂载 + LSPosed 签名修复」双模块方案，保留在 `ksu-module/` 与 [v1.0.0 Release](../../releases/tag/v1.0.0) 中仅供备选参考。日常使用请直接选择 **v2.0 单模块方案**。

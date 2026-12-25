SKIPUNZIP=0

APP_DIR="$MODPATH/system/product/priv-app/ColorAccessibilityAssistant"
LIB_DIR="$APP_DIR/lib/arm64"
REPLACE_DIR="$MODPATH/system/product/app/ColorAccessibilityAssistant"
TARGET_APK="$APP_DIR/ColorAccessibilityAssistant.apk"

mkdir -p "$LIB_DIR" "$REPLACE_DIR"
touch "$REPLACE_DIR/.replace"

find_apk() {
    if [ -f "$TARGET_APK" ]; then
        echo "$TARGET_APK"
        return 0
    fi
    if [ -f "/sdcard/Download/ColorAccessibilityAssistant.apk" ]; then
        echo "/sdcard/Download/ColorAccessibilityAssistant.apk"
        return 0
    fi
    for f in /sdcard/Download/*16.3.10*.apk; do
        if [ -f "$f" ]; then
            echo "$f"
            return 0
        fi
    done
    for f in /sdcard/Download/*语音摘记*.apk; do
        if [ -f "$f" ]; then
            echo "$f"
            return 0
        fi
    done
    return 1
}

SRC_APK="$(find_apk)"
if [ -z "$SRC_APK" ]; then
    abort "! 未找到 16.3.10 安装包，请先将 AI 语音摘记_16.3.10.apk 放入 /sdcard/Download/ 后重新刷入"
fi

ui_print "- 使用安装包: $SRC_APK"

if [ "$SRC_APK" != "$TARGET_APK" ]; then
    cp -f "$SRC_APK" "$TARGET_APK" || abort "! 复制 APK 失败"
fi

ui_print "- 正在解压 arm64-v8a 原生库 (.so)..."
rm -f "$LIB_DIR"/*.so
unzip -o -j "$TARGET_APK" "lib/arm64-v8a/*.so" -d "$LIB_DIR" >/dev/null 2>&1 || abort "! 解压 lib/arm64-v8a/*.so 失败"

SO_COUNT=$(ls -1 "$LIB_DIR"/*.so 2>/dev/null | wc -l)
if [ "$SO_COUNT" -eq 0 ]; then
    abort "! 未在 APK 中找到 lib/arm64-v8a/*.so，请确认安装包是否正确"
fi
ui_print "- 已解压 $SO_COUNT 个原生库"

set_perm_recursive "$MODPATH/system" 0 0 0755 0644
chcon -R u:object_r:system_file:s0 "$MODPATH/system" 2>/dev/null || true

if [ -f "/data/adb/hybrid-mount/config.toml" ]; then
    if ! grep -q '^\[rules\.aivoice_16310\]' /data/adb/hybrid-mount/config.toml; then
        ui_print "----------------------------------------"
        ui_print "! 检测到 Hybrid Mount 配置"
        ui_print "! 请在 /data/adb/hybrid-mount/config.toml 末尾添加:"
        ui_print "  [rules.aivoice_16310]"
        ui_print "  default_mode = \"vfs\""
        ui_print "  否则应用可能因命名空间卸载而闪退"
        ui_print "----------------------------------------"
    fi
fi

ui_print "- 安装完成，请确保同时启用 LSPosed 模块「AI语音摘记签名权限修复」（作用域：系统框架），然后重启手机"

package com.antigravity.aivoicesigfix;

import java.lang.reflect.Method;
import java.util.Set;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class Hook implements IXposedHookLoadPackage {
    private static final String TARGET_PKG = "com.coloros.accessibilityassistant";
    private static final String EXT_CLASS = "com.android.server.pm.permission.PermissionManagerServiceExtImpl";
    private static final String EXT_METHOD = "hookShouldGrantPermissionBySignature";

    private static volatile Method sGetPackageNameMethod;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || (!"android".equals(lpparam.packageName) && !"system".equals(lpparam.packageName))) {
            return;
        }
        try {
            Class<?> cls = Class.forName(EXT_CLASS, false, lpparam.classLoader);
            Set<?> hooked = XposedBridge.hookAllMethods(cls, EXT_METHOD, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        if (param.args == null || param.args.length == 0 || param.args[0] == null) {
                            return;
                        }
                        Object pkg = param.args[0];
                        Method m = sGetPackageNameMethod;
                        if (m == null || !m.getDeclaringClass().isInstance(pkg)) {
                            m = pkg.getClass().getMethod("getPackageName");
                            sGetPackageNameMethod = m;
                        }
                        Object pkgName = m.invoke(pkg);
                        if (TARGET_PKG.equals(pkgName)) {
                            param.setResult(Boolean.TRUE);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
            XposedBridge.log("AiVoiceSigFix: hooked " + EXT_METHOD + " count=" + (hooked != null ? hooked.size() : 0));
        } catch (Throwable t) {
            XposedBridge.log("AiVoiceSigFix: init failed: " + t);
        }
    }
}

package com.antigravity.aivoicesigfix;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class Hook implements IXposedHookLoadPackage {
    private static final String TARGET_PKG = "com.coloros.accessibilityassistant";

    private static final ThreadLocal<Object> sFakeSysVerPkg = new ThreadLocal<>();
    private static final AtomicBoolean sHookedVerCode = new AtomicBoolean(false);

    private static volatile Method sGetDisabledSystemPkgMethod;
    private static volatile Field sMPmField;
    private static volatile Field sMSettingsField;
    private static volatile Field sPackageNameField;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || (!"android".equals(lpparam.packageName) && !"system".equals(lpparam.packageName))) {
            return;
        }
        ClassLoader cl = lpparam.classLoader;

        int sigPerm = hookSigPerm(cl);
        int privPerm = hookPrivPerm(cl);
        int skipBootSig = hookSkipBootSig(cl);
        int scanInit = hookScanPackageForInit(cl);
        int downgrade = hookCheckDowngrade(cl);
        int verifySig = hookVerifySignatures(cl);
        int matchSysSig = hookMatchSignatureInSystem(cl);

        XposedBridge.log("AiVoiceSigFix v2: hooked sigPerm=" + sigPerm
                + " privPerm=" + privPerm
                + " skipBootSig=" + skipBootSig
                + " scanInit=" + scanInit
                + " downgrade=" + downgrade
                + " verifySig=" + verifySig
                + " matchSysSig=" + matchSysSig);
    }

    // 1. Signature permissions
    private int hookSigPerm(ClassLoader cl) {
        try {
            Class<?> cls = Class.forName(
                    "com.android.server.pm.permission.PermissionManagerServiceExtImpl", false, cl);
            Set<?> hooked = XposedBridge.hookAllMethods(
                    cls, "hookShouldGrantPermissionBySignature", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                if (param.args != null && param.args.length > 0
                                        && TARGET_PKG.equals(invokeGetPackageName(param.args[0]))) {
                                    param.setResult(Boolean.TRUE);
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
            return hooked != null ? hooked.size() : 0;
        } catch (Throwable t) {
            XposedBridge.log("AiVoiceSigFix v2: hookSigPerm failed: " + t);
            return 0;
        }
    }

    // 2. Privileged / OEM permissions fallback
    private int hookPrivPerm(ClassLoader cl) {
        try {
            Class<?> cls = Class.forName(
                    "com.android.server.permission.access.permission.AppIdPermissionPolicy", false, cl);
            Set<?> hooked = XposedBridge.hookAllMethods(
                    cls, "shouldGrantPrivilegedOrOemPermission", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                if (param.args != null && param.args.length > 1
                                        && TARGET_PKG.equals(invokeGetPackageName(param.args[1]))) {
                                    param.setResult(Boolean.TRUE);
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
            return hooked != null ? hooked.size() : 0;
        } catch (Throwable t) {
            XposedBridge.log("AiVoiceSigFix v2: hookPrivPerm failed: " + t);
            return 0;
        }
    }

    // 3. Boot scan /data/app signature check bypass
    private int hookSkipBootSig(ClassLoader cl) {
        try {
            Class<?> cls = Class.forName(
                    "com.android.server.pm.PackageManagerServiceExtImpl", false, cl);
            Set<?> hooked = XposedBridge.hookAllMethods(
                    cls, "skipSigCheckWhenDataToSystemInAddForInitLI", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                if (param.args != null && param.args.length > 0
                                        && TARGET_PKG.equals(invokeGetPackageName(param.args[0]))) {
                                    param.setResult(Boolean.TRUE);
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
            return hooked != null ? hooked.size() : 0;
        } catch (Throwable t) {
            XposedBridge.log("AiVoiceSigFix v2: hookSkipBootSig failed: " + t);
            return 0;
        }
    }

    // 4. Boot scan /product/app version-overwrite prevention
    private int hookScanPackageForInit(ClassLoader cl) {
        try {
            Class<?> cls = Class.forName(
                    "com.android.server.pm.InstallPackageHelper", false, cl);
            Set<?> hooked = XposedBridge.hookAllMethods(
                    cls, "scanPackageForInitLI", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                if (param.args == null || param.args.length == 0 || param.args[0] == null) {
                                    return;
                                }
                                Object parsedPkg = param.args[0];
                                if (!TARGET_PKG.equals(invokeGetPackageName(parsedPkg))) {
                                    return;
                                }
                                Object pathObj = invokeNoArg(parsedPkg, "getPath");
                                if (!(pathObj instanceof String)) {
                                    return;
                                }
                                String path = (String) pathObj;
                                if (path.startsWith("/data/")) {
                                    return;
                                }
                                if (hasDisabledSystemPkg(param.thisObject, TARGET_PKG)) {
                                    ensureVersionCodeHook(parsedPkg.getClass());
                                    sFakeSysVerPkg.set(parsedPkg);
                                    XposedBridge.log("AiVoiceSigFix: hiding system app versionCode for " + path);
                                }
                            } catch (Throwable ignored) {
                            }
                        }

                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                sFakeSysVerPkg.remove();
                            } catch (Throwable ignored) {
                            }
                        }
                    });
            return hooked != null ? hooked.size() : 0;
        } catch (Throwable t) {
            XposedBridge.log("AiVoiceSigFix v2: hookScanPackageForInit failed: " + t);
            return 0;
        }
    }

    private void ensureVersionCodeHook(Class<?> pkgClass) {
        if (!sHookedVerCode.compareAndSet(false, true)) {
            return;
        }
        try {
            Set<?> hooked = XposedBridge.hookAllMethods(
                    pkgClass, "getLongVersionCode", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                if (sFakeSysVerPkg.get() == param.thisObject) {
                                    param.setResult(0L);
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
            XposedBridge.log("AiVoiceSigFix v2: hooked getLongVersionCode on "
                    + pkgClass.getName() + " count=" + (hooked != null ? hooked.size() : 0));
        } catch (Throwable t) {
            sHookedVerCode.set(false);
            XposedBridge.log("AiVoiceSigFix v2: ensureVersionCodeHook failed: " + t);
        }
    }

    // 5. Install-time downgrade bypass
    private int hookCheckDowngrade(ClassLoader cl) {
        try {
            Class<?> cls = Class.forName(
                    "com.android.server.pm.PackageManagerServiceUtils", false, cl);
            Set<?> hooked = XposedBridge.hookAllMethods(
                    cls, "checkDowngrade", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                if (param.args == null || param.args.length == 0) {
                                    return;
                                }
                                Object pkgInfoLite = param.args[param.args.length - 1];
                                if (pkgInfoLite != null
                                        && TARGET_PKG.equals(readPackageNameField(pkgInfoLite))) {
                                    param.setResult(null);
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
            return hooked != null ? hooked.size() : 0;
        } catch (Throwable t) {
            XposedBridge.log("AiVoiceSigFix v2: hookCheckDowngrade failed: " + t);
            return 0;
        }
    }

    // 6. Install-time signature mismatch bypass
    private int hookVerifySignatures(ClassLoader cl) {
        try {
            Class<?> cls = Class.forName(
                    "com.android.server.pm.PackageManagerServiceUtils", false, cl);
            Set<?> hooked = XposedBridge.hookAllMethods(
                    cls, "verifySignatures", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                if (param.args == null || param.args.length < 3) {
                                    return;
                                }
                                if ((param.args[0] != null && TARGET_PKG.equals(invokeGetPackageName(param.args[0])))
                                        || (param.args[2] != null && TARGET_PKG.equals(invokeGetPackageName(param.args[2])))) {
                                    param.setResult(Boolean.TRUE);
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
            return hooked != null ? hooked.size() : 0;
        } catch (Throwable t) {
            XposedBridge.log("AiVoiceSigFix v2: hookVerifySignatures failed: " + t);
            return 0;
        }
    }

    // 7. System signature match helper
    private int hookMatchSignatureInSystem(ClassLoader cl) {
        try {
            Class<?> cls = Class.forName(
                    "com.android.server.pm.PackageManagerServiceUtils", false, cl);
            Set<?> hooked = XposedBridge.hookAllMethods(
                    cls, "matchSignatureInSystem", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                if (param.args != null && param.args.length > 0
                                        && TARGET_PKG.equals(param.args[0])) {
                                    param.setResult(Boolean.TRUE);
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
            return hooked != null ? hooked.size() : 0;
        } catch (Throwable t) {
            XposedBridge.log("AiVoiceSigFix v2: hookMatchSignatureInSystem failed: " + t);
            return 0;
        }
    }

    private static boolean hasDisabledSystemPkg(Object installPackageHelper, String pkgName) {
        try {
            if (installPackageHelper == null) {
                return false;
            }
            Field mPmField = sMPmField;
            if (mPmField == null) {
                mPmField = findField(installPackageHelper.getClass(), "mPm");
                sMPmField = mPmField;
            }
            Object mPm = mPmField.get(installPackageHelper);
            if (mPm == null) {
                return false;
            }
            Field mSettingsField = sMSettingsField;
            if (mSettingsField == null) {
                mSettingsField = findField(mPm.getClass(), "mSettings");
                sMSettingsField = mSettingsField;
            }
            Object mSettings = mSettingsField.get(mPm);
            if (mSettings == null) {
                return false;
            }
            Method m = sGetDisabledSystemPkgMethod;
            if (m == null || !m.getDeclaringClass().isInstance(mSettings)) {
                m = mSettings.getClass().getDeclaredMethod("getDisabledSystemPkgLPr", String.class);
                m.setAccessible(true);
                sGetDisabledSystemPkgMethod = m;
            }
            return m.invoke(mSettings, pkgName) != null;
        } catch (Throwable t) {
            XposedBridge.log("AiVoiceSigFix v2: hasDisabledSystemPkg failed: " + t);
            return false;
        }
    }

    private static Field findField(Class<?> cls, String name) throws NoSuchFieldException {
        Class<?> c = cls;
        while (c != null) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
                c = c.getSuperclass();
            }
        }
        throw new NoSuchFieldException(cls.getName() + "#" + name);
    }

    private static Object invokeNoArg(Object obj, String methodName) throws Exception {
        if (obj == null) {
            return null;
        }
        Method m = obj.getClass().getMethod(methodName);
        return m.invoke(obj);
    }

    private static String invokeGetPackageName(Object obj) throws Exception {
        Object res = invokeNoArg(obj, "getPackageName");
        return (res instanceof String) ? (String) res : null;
    }

    private static String readPackageNameField(Object obj) throws Exception {
        if (obj == null) {
            return null;
        }
        Field f = sPackageNameField;
        if (f == null || !f.getDeclaringClass().isInstance(obj)) {
            f = findField(obj.getClass(), "packageName");
            sPackageNameField = f;
        }
        Object val = f.get(obj);
        return (val instanceof String) ? (String) val : null;
    }
}

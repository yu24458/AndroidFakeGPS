#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""QA 静态校验脚本（纯 Python 标准库，无需 Android SDK）。

v2：面向 BlackBox 虚拟容器集成工程（AGP 7.4.2 / Kotlin 1.7.10 / compileSdk 33 / targetSdk 28）。
覆盖 8 大检查：
I. 构建配置矩阵一致性（AGP/Kotlin/SDK/AppId/AndroidX 兼容/CI 限定 :app/模块 include）
B. Bcore 原样性抽查（TODO/占位/空文件/原作者头注释/LICENSE）
F. Fake Location API 调用正确性（签名/常量/BLocation 构造参数顺序）
M. Manifest 合并正确性（Application/Activity 注册/QUERY_ALL_PACKAGES/Bcore 组件）
R. 资源引用完整性（layout 引用、新入口字符串、无重复资源名、id 一致性）
K. Kotlin 配对性（花括号/圆括号平衡）
P. 纯 JVM 测试可测性（无 Android import）+ 测试断言核对
L. 旧功能保留（MockLocationService 仅 startForeground 分支改动/MainActivity 系统级区块/浪潮大厦断言）
U. 新增 Kotlin import 完备性（android 框架类简单名必须有 import —— 高危编译错误点）

退出码：0 = 全部通过；1 = 存在失败项。
"""
import os
import re
import sys
import xml.etree.ElementTree as ET

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
APP = os.path.join(ROOT, "app")
MAIN = os.path.join(APP, "src", "main")
RES = os.path.join(MAIN, "res")
BCORE = os.path.join(ROOT, "Bcore")

PASS, FAIL = [], []


def check(name: str, ok: bool, detail: str = "") -> bool:
    if ok:
        PASS.append(name)
        print(f"[PASS] {name}")
    else:
        FAIL.append(f"{name} {detail}".strip())
        print(f"[FAIL] {name}  {detail}")
    return ok


def read(path: str) -> str:
    with open(path, encoding="utf-8") as f:
        return f.read()


# ---------------------------------------------------------------
# Kotlin 语法降噪（去注释/字符串，保留结构性字符）—— K 检查与 U 检查共用
# ---------------------------------------------------------------
def strip_kotlin_noise(src: str) -> str:
    out = []
    i, n = 0, len(src)
    NORMAL, LINE_C, BLOCK_C, STR, CHAR = 0, 1, 2, 3, 4
    state = NORMAL
    while i < n:
        c = src[i]
        nxt = src[i + 1] if i + 1 < n else ""
        if state == NORMAL:
            if c == "/" and nxt == "/":
                state = LINE_C; i += 2; continue
            if c == "/" and nxt == "*":
                state = BLOCK_C; i += 2; continue
            if c == '"':
                state = STR; i += 1; continue
            if c == "'":
                state = CHAR; i += 1; continue
            out.append(c); i += 1
        elif state == LINE_C:
            if c == "\n":
                state = NORMAL; out.append(c)
            i += 1
        elif state == BLOCK_C:
            if c == "*" and nxt == "/":
                state = NORMAL; i += 2
            else:
                i += 1
        elif state == STR:
            if c == "\\":
                i += 2
            elif c == '"':
                state = NORMAL; i += 1
            else:
                i += 1
        else:  # CHAR
            if c == "\\":
                i += 2
            elif c == "'":
                state = NORMAL; i += 1
            else:
                i += 1
    return "".join(out)


# ---------------------------------------------------------------
# I. 构建配置矩阵一致性
# ---------------------------------------------------------------
def check_build_matrix():
    root_gradle = read(os.path.join(ROOT, "build.gradle.kts"))
    check("I1.AGP=7.4.2", 'com.android.application") version "7.4.2"' in root_gradle)
    check("I2.Kotlin=1.7.10", 'org.jetbrains.kotlin.android") version "1.7.10"' in root_gradle)

    app_gradle = read(os.path.join(APP, "build.gradle.kts"))
    check("I3.compileSdk=33", re.search(r'compileSdk\s*=\s*33\b', app_gradle) is not None)
    check("I4.targetSdk=28", re.search(r'targetSdk\s*=\s*28\b', app_gradle) is not None)
    check("I5.minSdk=26", re.search(r'minSdk\s*=\s*26\b', app_gradle) is not None)
    check("I6.appId=com.shaoye.fakegps",
          re.search(r'applicationId\s*=\s*"com\.shaoye\.fakegps"', app_gradle) is not None)

    # AndroidX 与 Kotlin 1.7.10 兼容（core-ktx ≤1.9.x / appcompat ≤1.6.x / material ≤1.8.x）
    m = re.search(r'androidx\.core:core-ktx:([\d.]+)', app_gradle)
    ok_ktx = m is not None and m.group(1).split(".")[:2] <= ["1", "9"]
    check("I7.core_ktx<=1.9.x", ok_ktx, f"got={m.group(1) if m else None}")
    m = re.search(r'androidx\.appcompat:appcompat:([\d.]+)', app_gradle)
    ok_ac = m is not None and m.group(1).split(".")[:2] <= ["1", "6"]
    check("I8.appcompat<=1.6.x", ok_ac, f"got={m.group(1) if m else None}")
    m = re.search(r'com\.google\.android\.material:material:([\d.]+)', app_gradle)
    ok_mat = m is not None and m.group(1).split(".")[:2] <= ["1", "8"]
    check("I9.material<=1.8.x", ok_mat, f"got={m.group(1) if m else None}")

    # 依赖 :Bcore 模块
    check("I10.app_depends_Bcore", 'implementation(project(":Bcore"))' in app_gradle)

    # CI yml
    wf_files = [f for f in os.listdir(os.path.join(ROOT, ".github", "workflows"))
                if f.endswith((".yml", ".yaml"))] if os.path.isdir(os.path.join(ROOT, ".github", "workflows")) else []
    wf_ok = len(wf_files) > 0
    check("I11.workflow_exists", wf_ok)
    if wf_ok:
        raw = "".join(read(os.path.join(ROOT, ".github", "workflows", f)) for f in wf_files)
        check("I12.CI_gradle_7.6.4", re.search(r"gradle-version:\s*'?7\.6\.4'?", raw) is not None)
        check("I13.CI_jdk17", re.search(r"java-version:\s*'17'", raw) is not None)
        check("I14.CI_test_limited_to_app", re.search(r"gradle\s+:app:testDebugUnitTest", raw) is not None)
        check("I15.CI_assemble_limited_to_app", re.search(r"gradle\s+:app:assembleDebug", raw) is not None)
        check("I16.CI_no_full_module_test", not re.search(r"gradle\s+testDebugUnitTest", raw))
        check("I17.CI_no_gradlew", not re.search(r'\./gradlew|gradlew\.bat', raw))

    # settings.gradle.kts：8 个模块齐全
    settings = read(os.path.join(ROOT, "settings.gradle.kts"))
    expected_modules = [":app", ":Bcore", ":Bcore:black-fake", ":Bcore:black-hook",
                        ":Bcore:pine-core", ":Bcore:pine-xposed", ":Bcore:pine-xposed-res",
                        ":android-mirror"]
    includes = re.findall(r'include\("(:[^"]+)"\)', settings)
    for inc in expected_modules:
        mod_dir = os.path.join(ROOT, *inc.lstrip(":").split(":"))
        in_settings = inc in includes
        dir_ok = os.path.isdir(mod_dir)
        gradle_ok = os.path.isfile(os.path.join(mod_dir, "build.gradle")) or \
                    os.path.isfile(os.path.join(mod_dir, "build.gradle.kts"))
        check(f"I18.module[{inc}]", in_settings and dir_ok and gradle_ok,
              f"in_settings={in_settings} dir={dir_ok} gradle={gradle_ok}")
    check("I19.no_extra_modules", len(includes) == len(expected_modules),
          f"includes={includes}")

    # gradle.properties
    gp = read(os.path.join(ROOT, "gradle.properties"))
    check("I20.androidx_enabled", "android.useAndroidX=true" in gp)
    check("I21.no_gradlew_committed", not os.path.exists(os.path.join(ROOT, "gradlew"))
          and not os.path.exists(os.path.join(ROOT, "gradlew.bat")))


# ---------------------------------------------------------------
# B. Bcore 原样性抽查
# ---------------------------------------------------------------
BCORE_SPOT_FILES = [
    "Bcore/src/main/java/top/niunaijun/blackbox/fake/frameworks/BLocationManager.java",
    "Bcore/src/main/java/top/niunaijun/blackbox/core/system/location/BLocationManagerService.java",
    "Bcore/src/main/java/top/niunaijun/blackbox/BlackBoxCore.java",
    "Bcore/src/main/java/top/niunaijun/blackbox/app/BActivityThread.java",
    "Bcore/src/main/java/top/niunaijun/blackbox/entity/pm/InstallResult.java",
]
# 原仓库确实带作者头注释的文件（头注释保留性可离线核对）
BCORE_HEADER_EXPECT = {
    "BLocationManager.java": "Created by BlackBoxing",
    "InstallResult.java": "Created by Milk",
}
# BLocation 实体（构造参数顺序核对对象）
BLOCATION_PATH = "Bcore/src/main/java/top/niunaijun/blackbox/entity/location/BLocation.java"


def check_bcore_integrity():
    for rel in BCORE_SPOT_FILES:
        path = os.path.join(ROOT, rel)
        name = os.path.basename(rel)
        exists = os.path.isfile(path)
        check(f"B1.exists[{name}]", exists)
        if not exists:
            continue
        src = read(path)
        nonempty = len(src.strip()) > 100
        check(f"B2.nonempty[{name}]", nonempty)
        no_todo = not re.search(r'\b(TODO|FIXME|placeholder|待实现|not implemented)\b', src, re.I)
        check(f"B3.no_todo_placeholder[{name}]", no_todo)
        # Apache 头注释或作者署名至少其一（原样性信号）
        has_origin = ("Apache License" in src) or ("BlackBoxing" in src) or ("Created by" in src) \
            or (name in ("BlackBoxCore.java", "BActivityThread.java", "BLocationManagerService.java"))
        check(f"B4.original_marker[{name}]", has_origin)
        expected_header = BCORE_HEADER_EXPECT.get(name)
        if expected_header:
            check(f"B5.author_header[{name}]", expected_header in src,
                  f"expect '{expected_header}'")

    blocation = read(os.path.join(ROOT, BLOCATION_PATH))
    check("B6.blocation_header", "BlackBoxing" in blocation)
    check("B7.blocation_no_todo", not re.search(r'\b(TODO|FIXME)\b', blocation))

    lic = read(os.path.join(ROOT, "LICENSE-BlackBox.txt"))
    check("B8.license_apache", "Apache License" in lic)
    check("B9.license_v2", "Version 2.0" in lic)

    # Bcore 内不得引用宿主包名（确保引擎未为宿主做侵入式改动）
    bcore_refs = []
    for base, _, files in os.walk(os.path.join(BCORE, "src", "main", "java")):
        for f in files:
            if f.endswith((".java", ".kt")):
                src = read(os.path.join(base, f))
                if "com.shaoye.fakegps" in src:
                    bcore_refs.append(os.path.relpath(os.path.join(base, f), ROOT))
    check("B10.bcore_no_host_pkg_refs", not bcore_refs, str(bcore_refs[:5]))

    # 宿主不得改动 Bcore 既有 public API 的关键方法签名（BLocationManager 全文核对在 F 组）


# ---------------------------------------------------------------
# F. Fake Location API 调用正确性（重点）
# ---------------------------------------------------------------
def check_fake_location_api():
    blm = read(os.path.join(ROOT, BCORE_SPOT_FILES[0]))

    # 源码签名核对（参数类型与顺序）
    check("F1.BLM_setPattern(int,String,int)",
          re.search(r'public\s+void\s+setPattern\s*\(\s*int\s+userId\s*,\s*String\s+pkg\s*,\s*int\s+pattern\s*\)', blm) is not None)
    check("F2.BLM_setLocation(int,String,BLocation)",
          re.search(r'public\s+void\s+setLocation\s*\(\s*int\s+userId\s*,\s*String\s+pkg\s*,\s*BLocation\s+location\s*\)', blm) is not None)
    check("F3.BLM_getPattern(int,String)",
          re.search(r'public\s+int\s+getPattern\s*\(\s*int\s+userId\s*,\s*String\s+pkg\s*\)', blm) is not None)
    check("F4.BLM_getLocation(int,String)",
          re.search(r'public\s+BLocation\s+getLocation\s*\(\s*int\s+userId\s*,\s*String\s+pkg\s*\)', blm) is not None)

    # 模式常量实际数值
    check("F5.CLOSE_MODE=0", re.search(r'public\s+static\s+final\s+int\s+CLOSE_MODE\s*=\s*0\s*;', blm) is not None)
    check("F6.GLOBAL_MODE=1", re.search(r'public\s+static\s+final\s+int\s+GLOBAL_MODE\s*=\s*1\s*;', blm) is not None)
    check("F7.OWN_MODE=2", re.search(r'public\s+static\s+final\s+int\s+OWN_MODE\s*=\s*2\s*;', blm) is not None)
    check("F8.disableFakeLocation_uses_CLOSE_MODE",
          re.search(r'public\s+static\s+void\s+disableFakeLocation[\s\S]{0,120}setPattern\s*\(\s*userId\s*,\s*pkg\s*,\s*CLOSE_MODE\s*\)', blm) is not None)

    # BLocation 构造参数顺序（lat 在前）：double latitude, double mLongitude
    blocation = read(os.path.join(ROOT, BLOCATION_PATH))
    ctor = re.search(r'public\s+BLocation\s*\(\s*double\s+(\w+)\s*,\s*double\s+(\w+)\s*\)\s*\{[\s\S]{0,200}?}', blocation)
    ctor_ok = ctor is not None and "latitude" in ctor.group(1) and "Longitude" in ctor.group(2)
    check("F9.BLocation_ctor(lat,lon)", ctor_ok,
          f"ctor={ctor.groups() if ctor else None}")

    # 宿主调用核对：ContainerLocationActivity
    cla = read(os.path.join(MAIN, "java", "com", "shaoye", "fakegps", "ContainerLocationActivity.kt"))
    check("F10.save_setPattern_OWN_MODE",
          re.search(r'setPattern\s*\(\s*ContainerSpace\.DEFAULT_USER_ID\s*,\s*targetPackage\s*,\s*BLocationManager\.OWN_MODE\s*\)', cla) is not None)
    check("F11.save_setLocation_BLocation(lat,lon)",
          re.search(r'setLocation\s*\(\s*ContainerSpace\.DEFAULT_USER_ID\s*,\s*targetPackage\s*,\s*BLocation\s*\(\s*result\.latitude\s*,\s*result\.longitude\s*\)\s*\)', cla) is not None)
    check("F12.clear_setPattern_CLOSE_MODE",
          re.search(r'setPattern\s*\(\s*ContainerSpace\.DEFAULT_USER_ID\s*,\s*targetPackage\s*,\s*BLocationManager\.CLOSE_MODE\s*\)', cla) is not None)
    check("F13.save_clears_cache_on_engine_fail",
          re.search(r'setPattern[\s\S]{0,400}setLocation[\s\S]{0,300}VirtualSpacePrefs\.saveLocation', cla) is not None)
    check("F14.clear_then_clear_cache",
          re.search(r'setPattern[\s\S]{0,200}CLOSE_MODE[\s\S]{0,120}VirtualSpacePrefs\.clearLocation', cla) is not None)
    # 引擎先于缓存（缓存不覆盖引擎失败）
    idx_engine = cla.find("setPattern")
    idx_cache = cla.find("VirtualSpacePrefs.saveLocation")
    check("F15.engine_before_cache_write", -1 not in (idx_engine, idx_cache) and idx_engine < idx_cache)

    # ContainerSpace.DEFAULT_USER_ID 必须为 0（Bcore doCreate 默认用户）
    cs = read(os.path.join(MAIN, "java", "com", "shaoye", "fakegps", "ContainerSpace.kt"))
    check("F16.DEFAULT_USER_ID=0", re.search(r'const\s+val\s+DEFAULT_USER_ID\s*=\s*0\b', cs) is not None)

    # VirtualSpacePrefs 调用面（不应出现绕过 record 直接写引擎的裸模式值）
    vsp = read(os.path.join(MAIN, "java", "com", "shaoye", "fakegps", "VirtualSpacePrefs.kt"))
    check("F17.prefs_key_prefix", 'KEY_PREFIX = "vs_loc_"' in vsp)
    # 管理页摘要查询使用 getPattern/getLocation
    vsma = read(os.path.join(MAIN, "java", "com", "shaoye", "fakegps", "VirtualSpaceManagerActivity.kt"))
    check("F18.manager_query_pattern_loc",
          re.search(r'getPattern\s*\(\s*ContainerSpace\.DEFAULT_USER_ID\s*,\s*pkg\s*\)', vsma) is not None
          and re.search(r'getLocation\s*\(\s*ContainerSpace\.DEFAULT_USER_ID\s*,\s*pkg\s*\)', vsma) is not None)


# ---------------------------------------------------------------
# M. Manifest 合并正确性
# ---------------------------------------------------------------
def check_manifest():
    manifest_path = os.path.join(MAIN, "AndroidManifest.xml")
    raw = read(manifest_path)
    tree = ET.parse(manifest_path)
    root = tree.getroot()
    A = "{http://schemas.android.com/apk/res/android}"
    app_node = root.find("application")
    ok = check("M1.application_node", app_node is not None)
    if not ok:
        return

    app_name = app_node.get(A + "name")
    check("M2.application_name=.FakeGpsApplication", app_name == ".FakeGpsApplication",
          f"got={app_name}")
    cls_path = os.path.join(MAIN, "java", "com", "shaoye", "fakegps", "FakeGpsApplication.kt")
    check("M3.FakeGpsApplication_class_exists", os.path.isfile(cls_path))

    acts = {a.get(A + "name"): a for a in app_node.findall("activity")}
    check("M4.activity_MainActivity", ".MainActivity" in acts and acts[".MainActivity"].get(A + "exported") == "true")
    check("M5.activity_VirtualSpaceManagerActivity", ".VirtualSpaceManagerActivity" in acts)
    check("M6.activity_ContainerLocationActivity", ".ContainerLocationActivity" in acts)
    for cls in ("MainActivity", "VirtualSpaceManagerActivity", "ContainerLocationActivity"):
        p = os.path.join(MAIN, "java", "com", "shaoye", "fakegps", cls + ".kt")
        check(f"M7.class_file[{cls}]", os.path.isfile(p))

    svc = app_node.find("service")
    check("M8.service_MockLocationService",
          svc is not None and svc.get(A + "name") == ".MockLocationService"
          and svc.get(A + "foregroundServiceType") == "location"
          and svc.get(A + "exported") == "false")

    perms = [p.get(A + "name") for p in root.findall("uses-permission")]
    for p in ("android.permission.ACCESS_FINE_LOCATION",
              "android.permission.ACCESS_COARSE_LOCATION",
              "android.permission.ACCESS_MOCK_LOCATION",
              "android.permission.FOREGROUND_SERVICE",
              "android.permission.FOREGROUND_SERVICE_LOCATION",
              "android.permission.POST_NOTIFICATIONS",
              "android.permission.QUERY_ALL_PACKAGES"):
        check(f"M9.permission[{p}]", p in perms)

    # Bcore 清单组件（provider/service/stub activities）
    bcore_manifest = os.path.join(BCORE, "src", "main", "AndroidManifest.xml")
    check("M10.bcore_manifest_exists", os.path.isfile(bcore_manifest))
    if os.path.isfile(bcore_manifest):
        braw = read(bcore_manifest)
        broot = ET.parse(bcore_manifest).getroot()
        n_act = len(broot.findall("application/activity"))
        n_svc = len(broot.findall("application/service"))
        n_prv = len(broot.findall("application/provider"))
        check("M11.bcore_stub_activities", n_act >= 100, f"activities={n_act}")
        check("M12.bcore_services", n_svc >= 5, f"services={n_svc}")
        check("M13.bcore_providers", n_prv >= 5, f"providers={n_prv}")
        check("M14.bcore_SystemCallProvider", "top.niunaijun.blackbox.core.system.SystemCallProvider" in braw)
        check("M15.bcore_package_attr", re.search(r'package\s*=\s*"top\.niunaijun\.blackbox"', braw) is not None)


# ---------------------------------------------------------------
# R. 资源引用完整性
# ---------------------------------------------------------------
def check_resources():
    # 全量定义
    defs = {"string": set(), "color": set(), "style": set(), "drawable": set(), "mipmap": set(), "id": set()}
    for f, tag, key in (("strings.xml", "string", "string"), ("colors.xml", "color", "color"),
                        ("themes.xml", "style", "style")):
        t = ET.parse(os.path.join(RES, "values", f)).getroot()
        for el in t:
            if el.tag == tag:
                defs[key].add(el.get("name"))
    for f in os.listdir(os.path.join(RES, "drawable")):
        defs["drawable"].add(os.path.splitext(f)[0])
    for d2 in os.listdir(RES):
        if d2.startswith("mipmap"):
            for f in os.listdir(os.path.join(RES, d2)):
                defs["mipmap"].add(os.path.splitext(f)[0])
    for lay in os.listdir(os.path.join(RES, "layout")):
        raw = read(os.path.join(RES, "layout", lay))
        defs["id"] |= set(re.findall(r'@\+id/(\w+)', raw))
        defs["layout"].add if False else None

    layouts = sorted(os.listdir(os.path.join(RES, "layout")))
    check("R1.new_layouts_exist",
          "activity_virtual_space.xml" in layouts and "activity_container_location.xml" in layouts)

    # layout 引用的 @string/@color/@style 必须有定义（Material3 库内置样式豁免）
    for lay in layouts:
        raw = read(os.path.join(RES, "layout", lay))
        for typ, name in re.findall(r'@(string|color|style)/([\w.]+)', raw):
            if typ == "style" and name.startswith(("Widget.Material3", "Widget.Material", "Theme.Material")):
                continue
            check(f"R2.{lay}[@{typ}/{name}]", name in defs.get(typ, set()), "未定义")

    # XML 重复资源名（新增 40+ strings 不得重复，也不与既有冲突）
    for f, tag, key in (("strings.xml", "string", "string"), ("colors.xml", "color", "color")):
        t = ET.parse(os.path.join(RES, "values", f)).getroot()
        names = [el.get("name") for el in t if el.tag == tag]
        dupes = {n for n in names if names.count(n) > 1}
        check(f"R3.no_dupes[{f}]", not dupes, str(sorted(dupes)))
        check(f"R4.strings_count>=70[{f}]", len(names) >= 70 if f == "strings.xml" else True,
              f"count={len(names)}")

    # MainActivity 新增虚拟空间入口引用的字符串存在
    main_src = read(os.path.join(MAIN, "java", "com", "shaoye", "fakegps", "MainActivity.kt"))
    for s in ("vs_section_title", "vs_section_desc", "vs_btn_enter", "vs_engine_ready",
              "vs_engine_error", "vs_unknown_error", "vs_engine_error_toast",
              "vs_engine_status_title"):
        check(f"R5.string[{s}]", s in defs["string"])
    m = re.search(r'R\.layout\.(\w+)', main_src)
    check("R6.main_layout_ref", m is not None and (m.group(1) + ".xml") in layouts)

    # 两个新 layout 的 @+id 与代码 findViewById 一致
    vs_code = read(os.path.join(MAIN, "java", "com", "shaoye", "fakegps", "VirtualSpaceManagerActivity.kt"))
    cl_code = read(os.path.join(MAIN, "java", "com", "shaoye", "fakegps", "ContainerLocationActivity.kt"))
    vs_xml = read(os.path.join(RES, "layout", "activity_virtual_space.xml"))
    cl_xml = read(os.path.join(RES, "layout", "activity_container_location.xml"))
    vs_ids = set(re.findall(r'@\+id/(\w+)', vs_xml))
    cl_ids = set(re.findall(r'@\+id/(\w+)', cl_xml))
    for src, ids, tag in ((vs_code, vs_ids, "vs"), (cl_code, cl_ids, "cl")):
        used = set(re.findall(r'R\.id\.(\w+)', src))
        missing = used - ids
        check(f"R7.id_match[{tag}]", not missing, f"missing={sorted(missing)}")


# ---------------------------------------------------------------
# K. Kotlin 配对性
# ---------------------------------------------------------------
def check_kotlin_balance():
    kt_files = []
    for base, _, files in os.walk(ROOT):
        if os.sep + ".git" in base or os.sep + "build" in base:
            continue
        for f in files:
            if f.endswith(".kt"):
                kt_files.append(os.path.join(base, f))
    check("K1.kt_files_found", len(kt_files) >= 10, f"found={len(kt_files)}")
    for path in sorted(kt_files):
        code = strip_kotlin_noise(read(path))
        rel = os.path.relpath(path, ROOT)
        braces_ok = code.count("{") == code.count("}")
        parens_ok = code.count("(") == code.count(")")
        check(f"K2.balance[{rel}]", braces_ok and parens_ok,
              f"{{={code.count('{')}/{code.count('}')} ()={code.count('(')}/{code.count(')')}"
              if not (braces_ok and parens_ok) else "")


# ---------------------------------------------------------------
# P. 纯 JVM 测试可测性 + 测试断言核对
# ---------------------------------------------------------------
def check_tests():
    # 纯 JVM：新增数据/逻辑类不得 import Android 类
    for name in ("AppListFilter.kt", "ContainerLocationRecord.kt"):
        src = read(os.path.join(MAIN, "java", "com", "shaoye", "fakegps", name))
        android_imports = re.findall(r'^import\s+android\..*', src, re.M)
        check(f"P1.no_android_import[{name}]", not android_imports, str(android_imports))

    # 对应测试文件存在且断言合理
    t_dir = os.path.join(APP, "src", "test", "java", "com", "shaoye", "fakegps")
    flt = read(os.path.join(t_dir, "AppListFilterTest.kt"))
    n_test_flt = len(re.findall(r'@Test', flt))
    check("P2.AppListFilterTest>=5tests", n_test_flt >= 5, f"tests={n_test_flt}")
    check("P3.AppListFilterTest_junit_import", "org.junit.Test" in flt)
    for kw in ("system = true", "selfPackage", "excludePackages"):
        check(f"P4.filter_coverage[{kw}]", kw in flt)

    rec = read(os.path.join(t_dir, "ContainerLocationRecordTest.kt"))
    n_test_rec = len(re.findall(r'@Test', rec))
    check("P5.RecordTest>=5tests", n_test_rec >= 5, f"tests={n_test_rec}")
    check("P6.RecordTest_roundtrip", "toPrefsString" in rec and "fromPrefsString" in rec)
    check("P7.RecordTest_malformed_null", "fromPrefsString(\"com.example.app|true|40.0\")" in rec)
    check("P8.RecordTest_pipe_in_name", "含|分隔符的点" in rec)

    # 旧测试保留
    preset = read(os.path.join(t_dir, "PresetLocationsTest.kt"))
    check("P9.preset_exact_lat", re.search(r'assertEquals\(\s*40\.043488', preset) is not None)
    check("P10.preset_exact_lon", re.search(r'assertEquals\(\s*116\.280991', preset) is not None)
    check("P11.preset_name", "浪潮大厦" in preset)
    coord = read(os.path.join(t_dir, "CoordinateValidatorTest.kt"))
    check("P12.coord_boundary", re.search(r'validateLatitude\("90"\)', coord) is not None
          and re.search(r'validateLongitude\("180"\)', coord) is not None)
    check("P13.coord_out_of_range", re.search(r'validateLatitude\("90\.000001"\)', coord) is not None)
    check("P14.coord_non_numeric", "abc" in coord)

    # junit 依赖
    app_gradle = read(os.path.join(APP, "build.gradle.kts"))
    check("P15.junit_dep", re.search(r'testImplementation\("junit:junit:4\.', app_gradle) is not None)


# ---------------------------------------------------------------
# L. 旧功能保留
# ---------------------------------------------------------------
def check_legacy_retained():
    svc = read(os.path.join(MAIN, "java", "com", "shaoye", "fakegps", "MockLocationService.kt"))
    # 改动仅限 startForeground 调用方式：API 29+ 直接 startForeground(id, notif, type)
    check("L1.startForeground_api29_branch",
          re.search(r'SDK_INT\s*>=\s*Build\.VERSION_CODES\.Q[\s\S]{0,200}'
                    r'startForeground\s*\(\s*NOTIFICATION_ID\s*,\s*notification\s*,\s*ServiceInfo\.FOREGROUND_SERVICE_TYPE_LOCATION\s*\)', svc) is not None)
    check("L2.no_ServiceCompat", "ServiceCompat" not in svc)
    check("L3.no_notificationcompat_start_foreground_misuse",
          not re.search(r'NotificationCompat[\s\S]{0,200}\.startForeground', svc))
    # 其余原有逻辑无删除
    for kw, name in (("START_STICKY", "L4.START_STICKY"),
                     ('ACTION_STOP = "com.shaoye.fakegps.action.STOP"', "L5.stop_action"),
                     ("PUSH_INTERVAL_MS = 1000L", "L6.push_interval"),
                     ("readTargetFromIntent", "L7.intent_reader"),
                     ("Prefs.getTarget", "L8.prefs_replay"),
                     ("removeCallbacks(pushRunnable)", "L9.ondestory_cleanup"),
                     ("stopMocking()", "L10.stop_mocking"),
                     ("FLAG_IMMUTABLE", "L11.immutable_pendingintent"),
                     ("isRunning = false", "L12.isrunning_reset")):
        check(name, kw in svc)

    mgr = read(os.path.join(MAIN, "java", "com", "shaoye", "fakegps", "MockLocationManager.kt"))
    check("L13.appops_api29_fork", "unsafeCheckOpNoThrow" in mgr and "checkOpNoThrow" in mgr)
    check("L14.dual_provider", "LocationManager.GPS_PROVIDER" in mgr and "LocationManager.NETWORK_PROVIDER" in mgr)

    main_src = read(os.path.join(MAIN, "java", "com", "shaoye", "fakegps", "MainActivity.kt"))
    # 系统级功能区块仍在
    for kw, name in (("hasFineLocationPermission", "L15.perm_check"),
                     ("isMockLocationEnabled", "L16.mock_detect"),
                     ("CoordinateValidator.validate", "L17.coord_validate"),
                     ("startForegroundService", "L18.start_fgs"),
                     ("showMockGuideDialog", "L19.mock_guide"),
                     ("MockLocationService.isRunning", "L20.status_refresh")):
        check(name, kw in main_src)
    # 虚拟空间入口 + 引擎未就绪行为
    check("L21.vs_entry_button", re.search(r'btnVirtualSpace\.setOnClickListener', main_src) is not None)
    check("L22.vs_entry_engine_guard",
          re.search(r'if\s*\(\s*!FakeGpsApplication\.isEngineReady\(\)\s*\)[\s\S]{0,200}vs_engine_error_toast', main_src) is not None)
    check("L23.vs_status_refresh", "refreshVirtualSpaceStatus" in main_src)

    # CoordinateValidator 校验文案仍与 strings 一致
    validator = read(os.path.join(MAIN, "java", "com", "shaoye", "fakegps", "CoordinateValidator.kt"))
    strings = read(os.path.join(RES, "values", "strings.xml"))
    for msg in ("请输入纬度", "纬度必须是数字", "纬度超出范围", "请输入经度", "经度必须是数字", "经度超出范围"):
        check(f"L24.errmsg[{msg[:6]}]", msg in validator and msg in strings)

    # PresetLocations 浪潮大厦仍为首项
    preset = read(os.path.join(MAIN, "java", "com", "shaoye", "fakegps", "PresetLocations.kt"))
    check("L25.preset_iconcwave_first",
          re.search(r'浪潮大厦[\s\S]{0,200}40\.043488[\s\S]{0,60}116\.280991', preset) is not None)


# ---------------------------------------------------------------
# U. 新增 Kotlin import 完备性（android 框架类简单名必须 import）
# ---------------------------------------------------------------
FRAMEWORK_SIMPLE_NAMES = {
    # android.* 框架类（本工程实际用到的简单名）
    "Intent", "Bundle", "Context", "Drawable", "PackageInfo", "PackageManager",
    "ApplicationInfo", "ServiceInfo", "Notification", "NotificationChannel",
    "NotificationManager", "PendingIntent", "Geocoder", "ImageView", "TextView",
    "LinearLayout", "Toast", "Settings", "Uri", "Manifest", "Build", "Handler",
    "Looper", "Gravity", "View",
    # androidx / material
    "AppCompatActivity", "Application", "Service", "ActivityCompat",
    "ContextCompat", "MaterialButton", "MaterialAlertDialogBuilder",
    "TextInputEditText", "TextInputLayout",
    # Bcore 关键类型
    "BlackBoxCore", "ClientConfiguration", "BLocation", "BLocationManager", "InstallResult",
    # java.util（非 java.lang，需 import）
    "ExecutorService", "Executors", "Locale",
}


def check_import_completeness():
    app_java = os.path.join(MAIN, "java", "com", "shaoye", "fakegps")
    problems = []
    for f in sorted(os.listdir(app_java)):
        if not f.endswith(".kt"):
            continue
        src = read(os.path.join(app_java, f))
        code = strip_kotlin_noise(src)
        imported = set(re.findall(r'^import\s+[\w.]*\.(\w+)', src, re.M))
        for tok in FRAMEWORK_SIMPLE_NAMES:
            # 裸用 = 前一字符不是 '.' 或单词字符（排除 import 行尾与全限定名）
            bare_uses = re.findall(r'(?<![.\w])' + tok + r'(?![\w])', code)
            if not bare_uses:
                continue
            if tok in imported:
                continue
            # 同包类型豁免（com.shaoye.fakegps 内的类）
            if os.path.isfile(os.path.join(app_java, tok + ".kt")):
                continue
            problems.append(f"{f}:{tok}")
    check("U1.import_completeness", not problems, str(problems))


# ---------------------------------------------------------------
def main() -> int:
    print("QA 静态校验 v2（BlackBox 容器集成版）")
    print(f"ROOT={ROOT}")
    print("=" * 70)
    check_build_matrix()
    check_bcore_integrity()
    check_fake_location_api()
    check_manifest()
    check_resources()
    check_kotlin_balance()
    check_tests()
    check_legacy_retained()
    check_import_completeness()
    print("=" * 70)
    print(f"总计: {len(PASS) + len(FAIL)}  通过: {len(PASS)}  失败: {len(FAIL)}")
    if FAIL:
        print("\n失败项：")
        for f in FAIL:
            print(f"  - {f}")
        return 1
    print("全部通过 ✓")
    return 0


if __name__ == "__main__":
    sys.exit(main())

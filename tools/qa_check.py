#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""QA 静态校验脚本（纯 Python 标准库，无需 Android SDK）。

覆盖 7 大检查：
1. Kotlin 源码配对性（花括号/圆括号平衡，忽略注释与字符串字面量）
2. Manifest <-> 代码组件一致性
3. 资源引用完整性（双向：res 定义 vs 代码/XML 引用）
4. Gradle 一致性（模块、钉死版本、仓库）
5. GitHub Workflow 校验
6. XML 良构性（xml.etree 全量解析）
7. 单元测试断言核对（浪潮大厦精确坐标、边界与越界覆盖）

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

PASS, FAIL = [], []


def check(name: str, ok: bool, detail: str = "") -> bool:
    if ok:
        PASS.append(name)
        print(f"[PASS] {name}")
    else:
        FAIL.append(f"{name} {detail}".strip())
        print(f"[FAIL] {name}  {detail}")
    return ok


# ---------------------------------------------------------------
# 1. Kotlin 源码配对性
# ---------------------------------------------------------------
def strip_kotlin_noise(src: str) -> str:
    """去除注释与字符串/字符字面量，保留结构性字符。"""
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


def check_kotlin_balance():
    kt_files = []
    for base, _, files in os.walk(ROOT):
        if "build" + os.sep in base + os.sep or "\\.gradle\\" in base or "/.gradle/" in base:
            continue
        for f in files:
            if f.endswith(".kt"):
                kt_files.append(os.path.join(base, f))
    check("K1.kt_files_found", len(kt_files) >= 10, f"found={len(kt_files)}")
    all_ok = True
    for path in sorted(kt_files):
        src = open(path, encoding="utf-8").read()
        code = strip_kotlin_noise(src)
        rel = os.path.relpath(path, ROOT)
        braces_ok = code.count("{") == code.count("}")
        parens_ok = code.count("(") == code.count(")")
        check(f"K2.balance[{rel}]", braces_ok and parens_ok,
              f"{{={code.count('{')}/{code.count('}')} ()={code.count('(')}/{code.count(')')}" if not (braces_ok and parens_ok) else "")
        all_ok = all_ok and braces_ok and parens_ok
    return all_ok


# ---------------------------------------------------------------
# 2. Manifest <-> 代码组件
# ---------------------------------------------------------------
def check_manifest():
    manifest_path = os.path.join(MAIN, "AndroidManifest.xml")
    tree = ET.parse(manifest_path)
    root = tree.getroot()
    ANDROID = "{http://schemas.android.com/apk/res/android}"
    ns_from_gradle = None
    gradle_src = open(os.path.join(APP, "build.gradle.kts"), encoding="utf-8").read()
    m = re.search(r'namespace\s*=\s*"([^"]+)"', gradle_src)
    if m:
        ns_from_gradle = m.group(1)

    app_node = root.find("application")
    ok = check("M1.application_node", app_node is not None)
    if not ok:
        return False

    # activity / service 类名 -> 实际 Kotlin 文件
    comp_ok = True
    for tag in ("activity", "service"):
        for node in app_node.findall(tag):
            name = node.get(ANDROID + "name", "")
            if name.startswith("."):
                fqcn = (ns_from_gradle or "") + name
            else:
                fqcn = name
            if ns_from_gradle and not fqcn.startswith(ns_from_gradle):
                fqcn = ns_from_gradle + "." + fqcn
            rel = fqcn.replace(".", os.sep)
            kt = os.path.join(MAIN, "java", rel + ".kt")
            exists = os.path.isfile(kt)
            check(f"M2.component[{tag}:{name}]", exists, f"missing {kt}")
            if exists:
                src = open(kt, encoding="utf-8").read()
                cls = os.path.basename(rel)
                declared = re.search(r"(?:class|object)\s+" + re.escape(cls) + r"\b", src)
                check(f"M3.class_decl[{cls}]", declared is not None)
                comp_ok = comp_ok and declared is not None
            comp_ok = comp_ok and exists

    svc = app_node.find("service")
    fst = svc.get(ANDROID + "foregroundServiceType") if svc is not None else None
    check("M4.service_foregroundServiceType=location", fst == "location", f"got={fst}")
    svc_exported = svc.get(ANDROID + "exported") if svc is not None else None
    check("M5.service_exported=false", svc_exported == "false", f"got={svc_exported}")

    act = app_node.find("activity")
    act_exported = act.get(ANDROID + "exported") if act is not None else None
    check("M6.activity_exported=true(API31+必须)", act_exported == "true", f"got={act_exported}")
    launcher = act.find("intent-filter/action[@{http://schemas.android.com/apk/res/android}name='android.intent.action.MAIN']") is not None
    check("M7.launcher_intent_filter", launcher)

    perms = [p.get(ANDROID + "name") for p in root.findall("uses-permission")]
    for p in ("android.permission.ACCESS_FINE_LOCATION",
              "android.permission.ACCESS_COARSE_LOCATION",
              "android.permission.FOREGROUND_SERVICE",
              "android.permission.FOREGROUND_SERVICE_LOCATION",
              "android.permission.POST_NOTIFICATIONS"):
        check(f"M8.permission[{p}]", p in perms)
    return comp_ok


# ---------------------------------------------------------------
# 3. 资源引用完整性（双向）
# ---------------------------------------------------------------
RES_TYPE_DIRS = {"drawable": "drawable", "mipmap": "mipmap-anydpi-v26", "color": None, "string": None, "style": None}


def collect_definitions():
    defs = {"string": set(), "color": set(), "style": set(), "drawable": set(), "mipmap": set(), "id": set()}
    strings_xml = os.path.join(RES, "values", "strings.xml")
    t = ET.parse(strings_xml)
    for el in t.getroot():
        if el.tag == "string":
            defs["string"].add(el.get("name"))
    colors_xml = os.path.join(RES, "values", "colors.xml")
    t = ET.parse(colors_xml)
    for el in t.getroot():
        if el.tag == "color":
            defs["color"].add(el.get("name"))
    themes_xml = os.path.join(RES, "values", "themes.xml")
    t = ET.parse(themes_xml)
    for el in t.getroot():
        if el.tag == "style":
            defs["style"].add(el.get("name"))
    d = os.path.join(RES, "drawable")
    for f in os.listdir(d):
        defs["drawable"].add(os.path.splitext(f)[0])
    for d2 in os.listdir(RES):
        if d2.startswith("mipmap"):
            for f in os.listdir(os.path.join(RES, d2)):
                defs["mipmap"].add(os.path.splitext(f)[0])
    layout_xml = os.path.join(RES, "layout", "activity_main.xml")
    raw = open(layout_xml, encoding="utf-8").read()
    defs["id"] |= set(re.findall(r'@\+id/(\w+)', raw))
    return defs


def collect_references():
    refs = set()
    res_files = []
    for base, _, files in os.walk(RES):
        for f in files:
            if f.endswith(".xml"):
                res_files.append(os.path.join(base, f))
    res_files.append(os.path.join(MAIN, "AndroidManifest.xml"))
    ref_re = re.compile(r'@(string|color|drawable|mipmap|style)/([\w.]+)')
    for path in res_files:
        raw = open(path, encoding="utf-8").read()
        for typ, name in ref_re.findall(raw):
            refs.add((typ, name))
    # Kotlin 代码引用 R.string.xxx / R.color.xxx / R.drawable.xxx / R.layout.xxx / R.id.xxx
    kt_refs = set()
    for base, _, files in os.walk(os.path.join(MAIN, "java")):
        for f in files:
            if f.endswith(".kt"):
                raw = open(os.path.join(base, f), encoding="utf-8").read()
                for typ, name in re.findall(r'\bR\.(string|color|drawable|layout|id)\.(\w+)', raw):
                    kt_refs.add((typ, name))
    return refs, kt_refs


def check_resources():
    defs = collect_definitions()
    xml_refs, kt_refs = collect_references()

    # Kotlin R.* 引用必须有定义
    for typ, name in sorted(kt_refs):
        if typ == "layout":
            ok = name == "activity_main"
        else:
            ok = name in defs.get(typ, set())
        check(f"R1.code_ref[R.{typ}.{name}]", ok, "未定义" if not ok else "")

    # XML @type/name 引用必须有定义
    # 豁免 Material Components 依赖库内置样式（由 com.google.android.material:material 提供）
    LIB_STYLE_PREFIXES = ("Widget.Material3", "Widget.Material", "Theme.Material")
    for typ, name in sorted(xml_refs):
        if typ == "style" and name.startswith(LIB_STYLE_PREFIXES):
            check(f"R2.xml_ref[@{typ}/{name}](library)", True)
            continue
        ok = name in defs.get(typ, set())
        check(f"R2.xml_ref[@{typ}/{name}]", ok, "未定义" if not ok else "")

    # 反向：关键必需资源确实存在
    for required in ("string:app_name", "string:notif_action_stop", "string:notif_content_format",
                     "color:status_green", "color:status_orange", "color:status_gray",
                     "drawable:ic_notification", "drawable:ic_launcher_foreground",
                     "mipmap:ic_launcher", "mipmap:ic_launcher_round", "style:Theme.FakeGPS"):
        t, n = required.split(":")
        check(f"R3.required[{required}]", n in defs[t])

    # activity_main.xml 的 @+id 与代码 findViewById 一致性（代码引用的 id 必须在布局中）
    return True


# ---------------------------------------------------------------
# 4. Gradle 一致性
# ---------------------------------------------------------------
def check_gradle():
    settings = open(os.path.join(ROOT, "settings.gradle.kts"), encoding="utf-8").read()
    includes = re.findall(r'include\("(:[\w-]+)"\)', settings)
    for inc in includes:
        mod_dir = os.path.join(ROOT, inc.lstrip(":"))
        check(f"G1.module[{inc}]", os.path.isdir(mod_dir), mod_dir)

    app_gradle = open(os.path.join(APP, "build.gradle.kts"), encoding="utf-8").read()
    expect = [
        ("G2.applicationId", r'applicationId\s*=\s*"com\.shaoye\.fakegps"', "com.shaoye.fakegps"),
        ("G3.minSdk=26", r'minSdk\s*=\s*26', "26"),
        ("G4.targetSdk=34", r'targetSdk\s*=\s*34', "34"),
        ("G5.compileSdk=34", r'compileSdk\s*=\s*34', "34"),
        ("G6.versionCode=1", r'versionCode\s*=\s*1', "1"),
        ("G7.versionName=1.0.0", r'versionName\s*=\s*"1\.0\.0"', "1.0.0"),
    ]
    for name, pat, _ in expect:
        check(name, re.search(pat, app_gradle) is not None)

    root_gradle = open(os.path.join(ROOT, "build.gradle.kts"), encoding="utf-8").read()
    check("G8.AGP=8.5.2", 'com.android.application") version "8.5.2"' in root_gradle)
    check("G9.Kotlin=1.9.24", 'org.jetbrains.kotlin.android") version "1.9.24"' in root_gradle)

    # JDK 17
    check("G10.jvmTarget=17", re.search(r'jvmTarget\s*=\s*"17"', app_gradle) is not None)
    check("G11.java_compat_17", "VERSION_17" in app_gradle)

    # 仓库：不允许需要密钥/私服的仓库
    for gf in ("settings.gradle.kts", os.path.join(APP, "build.gradle.kts"), os.path.join(ROOT, "build.gradle.kts")):
        src = open(os.path.join(ROOT if isinstance(gf, str) and not os.path.isabs(gf) else gf, ) if False else gf, encoding="utf-8").read() \
            if os.path.isabs(gf) else open(os.path.join(ROOT, gf), encoding="utf-8").read()
        bad = re.findall(r'(maven\s*\(\s*\{[^}]*url|credentials|Artifactory|nexus)', src, re.I)
        check(f"G12.no_private_repo[{os.path.basename(gf)}]", not bad, str(bad) if bad else "")

    # gradle.properties
    gp = open(os.path.join(ROOT, "gradle.properties"), encoding="utf-8").read()
    check("G13.androidx_enabled", "android.useAndroidX=true" in gp)

    # 不提交 gradlew（工程内不应存在 gradlew 脚本）
    check("G14.no_gradlew_committed", not os.path.exists(os.path.join(ROOT, "gradlew"))
          and not os.path.exists(os.path.join(ROOT, "gradlew.bat")))


# ---------------------------------------------------------------
# 5. Workflow 校验
# ---------------------------------------------------------------
def check_workflow():
    wf_path = os.path.join(ROOT, ".github", "workflows", "build-apk.yml")
    ok_exists = check("W1.workflow_exists", os.path.isfile(wf_path))
    if not ok_exists:
        return
    raw = open(wf_path, encoding="utf-8").read()
    check("W2.gradle_version_8.7", re.search(r"gradle-version:\s*'8\.7'", raw) is not None)
    check("W3.setup_gradle_v3", "gradle/actions/setup-gradle@v3" in raw)
    check("W4.jdk17", re.search(r"java-version:\s*'17'", raw) is not None)
    check("W5.assembleDebug", "gradle assembleDebug" in raw)
    check("W6.testDebugUnitTest", "gradle testDebugUnitTest" in raw)
    check("W7.artifact_name", "FakeGPS-debug-apk" in raw)
    check("W8.no_gradlew_reference", not re.search(r'\./gradlew|gradlew\.bat', raw))
    check("W9.apk_path", "app/build/outputs/apk/debug/app-debug.apk" in raw)


# ---------------------------------------------------------------
# 6. XML 良构性
# ---------------------------------------------------------------
def check_xml_wellformed():
    xml_files = []
    for base, _, files in os.walk(ROOT):
        if os.sep + ".git" in base or os.sep + "build" in base:
            continue
        for f in files:
            if f.endswith(".xml"):
                xml_files.append(os.path.join(base, f))
    check("X1.xml_files_found", len(xml_files) >= 8, f"found={len(xml_files)}")
    for path in sorted(xml_files):
        rel = os.path.relpath(path, ROOT)
        try:
            ET.parse(path)
            check(f"X2.wellformed[{rel}]", True)
        except ET.ParseError as e:
            check(f"X2.wellformed[{rel}]", False, str(e))


# ---------------------------------------------------------------
# 7. 测试断言核对
# ---------------------------------------------------------------
def check_test_assertions():
    preset_test = open(os.path.join(APP, "src", "test", "java", "com", "shaoye", "fakegps",
                                    "PresetLocationsTest.kt"), encoding="utf-8").read()
    check("T1.preset_exact_lat", re.search(r'assertEquals\(\s*40\.043488', preset_test) is not None)
    check("T2.preset_exact_lon", re.search(r'assertEquals\(\s*116\.280991', preset_test) is not None)
    check("T3.preset_name", "浪潮大厦" in preset_test)
    check("T4.preset_address", "北京市海淀区西北旺东路10号院东区20号" in preset_test)

    coord_test = open(os.path.join(APP, "src", "test", "java", "com", "shaoye", "fakegps",
                                   "CoordinateValidatorTest.kt"), encoding="utf-8").read()
    # 边界：±90 / ±180 被接受
    check("T5.lat_boundary_-90", re.search(r'validateLatitude\("-90"\)', coord_test) is not None)
    check("T6.lat_boundary_90", re.search(r'validateLatitude\("90"\)', coord_test) is not None)
    check("T7.lon_boundary_-180", re.search(r'validateLongitude\("-180"\)', coord_test) is not None)
    check("T8.lon_boundary_180", re.search(r'validateLongitude\("180"\)', coord_test) is not None)
    # 越界
    check("T9.lat_out_of_range", re.search(r'validateLatitude\("90\.000001"\)', coord_test) is not None
          and re.search(r'validateLatitude\("-90\.000001"\)', coord_test) is not None)
    check("T10.lon_out_of_range", re.search(r'validateLongitude\("180\.000001"\)', coord_test) is not None
          and re.search(r'validateLongitude\("-180\.5"\)', coord_test) is not None)
    # 非数字 / 空白
    check("T11.non_numeric", "abc" in coord_test and "1.2.3" in coord_test)
    check("T12.blank", 'validate("", "  ")' in coord_test)

    # 校验器错误文案与 strings.xml 一致
    validator = open(os.path.join(MAIN, "java", "com", "shaoye", "fakegps", "CoordinateValidator.kt"),
                     encoding="utf-8").read()
    strings = open(os.path.join(RES, "values", "strings.xml"), encoding="utf-8").read()
    pairs = [
        ("请输入纬度", "error_latitude_blank"),
        ("纬度必须是数字", "error_latitude_not_number"),
        ("纬度超出范围（-90 ~ 90）", "error_latitude_out_of_range"),
        ("请输入经度", "error_longitude_blank"),
        ("经度必须是数字", "error_longitude_not_number"),
        ("经度超出范围（-180 ~ 180）", "error_longitude_out_of_range"),
    ]
    for msg, res_name in pairs:
        in_validator = msg in validator
        in_strings = f'name="{res_name}"' in strings and msg in strings
        check(f"T13.errmsg_match[{res_name}]", in_validator and in_strings)

    # 检查链顺序：权限 -> 通知 -> 模拟检测 -> 坐标校验（经批准的顺序）
    main_src = open(os.path.join(MAIN, "java", "com", "shaoye", "fakegps", "MainActivity.kt"),
                    encoding="utf-8").read()
    idx_perm = main_src.find("hasFineLocationPermission")
    idx_notif = main_src.find("hasNotificationPermission", idx_perm)
    idx_mock = main_src.find("isMockLocationEnabled", idx_notif)
    idx_coord = main_src.find("CoordinateValidator.validate", idx_mock)
    check("T14.chain_order_perm<notif<mock<coord",
          -1 not in (idx_perm, idx_notif, idx_mock, idx_coord) and idx_perm < idx_notif < idx_mock < idx_coord,
          f"idx={idx_perm},{idx_notif},{idx_mock},{idx_coord}")
    # 通知权限仅在 API 33+ 检查
    check("T15.notif_api33_guard",
          re.search(r'Build\.VERSION\.SDK_INT >= Build\.VERSION_CODES\.TIRAMISU', main_src) is not None)
    # 防重复点击
    check("T16.busy_guard", re.search(r'if\s*\(\s*busy\s*\)\s*return', main_src) is not None)
    # onResume 刷新
    check("T17.onResume_refresh", re.search(r'override fun onResume[\s\S]{0,300}refreshStatus\(\)', main_src) is not None)
    # START_STICKY + Prefs 重放
    svc = open(os.path.join(MAIN, "java", "com", "shaoye", "fakegps", "MockLocationService.kt"),
               encoding="utf-8").read()
    check("T18.START_STICKY", "START_STICKY" in svc)
    check("T19.sticky_replay_prefs", re.search(r'readTargetFromIntent\(intent\)\s*\?:\s*Prefs\.getTarget', svc) is not None)
    check("T20.stop_action", 'ACTION_STOP = "com.shaoye.fakegps.action.STOP"' in svc
          and re.search(r'addAction\(0,\s*getString\(R\.string\.notif_action_stop\),\s*stopIntent\)', svc) is not None)
    check("T21.push_interval_1s", "PUSH_INTERVAL_MS = 1000L" in svc)
    check("T22.onDestroy_cleanup", re.search(r'override fun onDestroy[\s\S]*?removeCallbacks\(pushRunnable\)[\s\S]*?stopMocking\(\)[\s\S]*?isRunning = false', svc) is not None)

    mgr = open(os.path.join(MAIN, "java", "com", "shaoye", "fakegps", "MockLocationManager.kt"),
               encoding="utf-8").read()
    check("T23.dual_provider", "LocationManager.GPS_PROVIDER" in mgr and "LocationManager.NETWORK_PROVIDER" in mgr)
    check("T24.accuracy_3f", re.search(r'accuracy\s*=\s*3\.0f', mgr) is not None)
    check("T25.time_current", re.search(r'time\s*=\s*System\.currentTimeMillis\(\)', mgr) is not None)
    check("T26.appops_version_fork",
          "unsafeCheckOpNoThrow" in mgr and "checkOpNoThrow" in mgr
          and re.search(r'SDK_INT >= Build\.VERSION_CODES\.Q[\s\S]{0,200}unsafeCheckOpNoThrow', mgr) is not None)
    check("T27.remove_iae_catch", re.search(r'removeTestProvider\(provider\)[\s\S]{0,120}catch\s*\(\s*e:\s*IllegalArgumentException', mgr) is not None)


# ---------------------------------------------------------------
def main() -> int:
    print(f"QA 静态校验  ROOT={ROOT}")
    print("=" * 70)
    check_kotlin_balance()
    check_manifest()
    check_resources()
    check_gradle()
    check_workflow()
    check_xml_wellformed()
    check_test_assertions()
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

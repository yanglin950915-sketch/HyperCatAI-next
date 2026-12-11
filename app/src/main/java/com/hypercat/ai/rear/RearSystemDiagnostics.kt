package com.hypercat.ai.rear

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.IBinder
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class RearPrivilegeBackend { ROOT, SHIZUKU }

object RearSystemDiagnostics {
    private val commands = mapOf(
            "miui_properties" to "getprop ro.miui.ui.version.name; getprop ro.build.version.incremental; getprop ro.product.model; getprop ro.product.device",
            "system_packages" to "pm list packages | grep -Ei 'thememanager|subscreencenter|smart|assistant|mishare'",
            "display_service" to "dumpsys display",
            "theme_manager_storage" to "find /storage/emulated/0/Android/data/com.android.thememanager/files/MIUI -maxdepth 5 -type f 2>/dev/null | head -200",
            "target_package_details" to """
                for p in com.xiaomi.subscreencenter com.android.thememanager com.android.systemui com.miui.personalassistant; do
                  echo "===== PACKAGE: ${'$'}p ====="
                  pm path "${'$'}p" 2>&1
                  dumpsys package "${'$'}p" 2>/dev/null | grep -E 'Package \[|versionName=|versionCode=|codePath=|Activity Resolver Table|Receiver Resolver Table|Service Resolver Table|Provider Resolver Table|requested permissions:|install permissions:|declared permissions:|android\.permission|com\.xiaomi|com\.miui|exported=' | head -260
                done
            """.trimIndent(),
            "binder_services" to """
                echo '===== service list ====='
                service list 2>&1 | grep -Ei 'subscreen|rear|theme|assistant|widget|miui|xiaomi'
                echo '===== dumpsys services ====='
                dumpsys -l 2>&1 | grep -Ei 'subscreen|rear|theme|assistant|widget|miui|xiaomi'
            """.trimIndent(),
            "card_storage_paths" to """
                for d in /system/media/rearscreen/appcard/default /product/media/rearscreen/appcard/default /system/media/rearscreen /product/media/rearscreen /data/system/theme_magic/users/0/rearScreenAiApp_Theme /storage/emulated/0/Android/data/com.android.thememanager/files/MIUI; do
                  echo "===== PATH: ${'$'}d ====="
                  if [ -d "${'$'}d" ]; then
                    ls -la "${'$'}d" 2>&1
                    find "${'$'}d" -maxdepth 5 -type f 2>/dev/null | head -240
                  else
                    echo "NOT_FOUND_OR_NOT_ACCESSIBLE"
                  fi
                done
            """.trimIndent(),
            "theme_manager_components" to "dumpsys package com.android.thememanager 2>&1 | grep -E 'Activity|Service|Receiver|Provider|Permission|com.android.thememanager|com.miui|com.xiaomi|exported=' | head -500",
            "subscreen_components" to "dumpsys package com.xiaomi.subscreencenter 2>&1 | grep -E 'Activity|Service|Receiver|Provider|Permission|com.xiaomi.subscreencenter|com.miui|com.xiaomi|exported=' | head -500",
            "card_sample_inspection" to """
                echo '===== system rearScreen catalog: compact schema ====='
                f=/system/media/rearscreen/appcard/default/rearScreen.json
                [ -f "${'" ] || f=/product/media/rearscreen/appcard/default/rearScreen.json
                if [ -f "$f" ]; then
                  ls -l "$f"
                  grep -E '"(categoryName|type|resType|resId|priority|bindApp|bindAppVersion|isPreset|isMigrated|mtzPath|appIconPath|previewLightPath|previewDarkPath)"' "$f" | head -180
                fi
                echo '===== subscreen registration config candidates ====='
                for f in /data/system/theme_magic/users/0/subscreencenter/config/appInfo.json /data/system/theme_magic/users/0/subscreencenter/config/widget.json; do
                  if [ -f "$f" ]; then echo "===== FILE: $f ====="; ls -l "$f"; head -c 7000 "$f"; echo; fi
                done
                echo '===== smart partner extracted MAML samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_companion
                n=0
                for d in "$base"/maml/*; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== PARTNER DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  for name in description.xml editConfig; do
                    f="$d/$name"
                    if [ -f "$f" ]; then echo "===== FILE: $f ====="; head -c 7000 "$f"; echo; fi
                  done
                  if [ -e "$d/rearscreen" ]; then
                    echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"
                    unzip -l "$d/rearscreen" 2>&1 | head -45
                  fi
                done
                echo '===== smart partner MTZ archives ====='
                n=0
                for f in "$base"/tasks/*.mtz; do
                  [ -f "$f" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== MTZ: $f ====="; ls -l "$f"
                  unzip -l "$f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }f" ] || f=/product/media/rearscreen/appcard/default/rearScreen.json
                if [ -f "${'" ]; then
                  ls -l "$f"
                  grep -E '"(categoryName|type|resType|resId|priority|bindApp|bindAppVersion|isPreset|isMigrated|mtzPath|appIconPath|previewLightPath|previewDarkPath)"' "$f" | head -180
                fi
                echo '===== subscreen registration config candidates ====='
                for f in /data/system/theme_magic/users/0/subscreencenter/config/appInfo.json /data/system/theme_magic/users/0/subscreencenter/config/widget.json; do
                  if [ -f "$f" ]; then echo "===== FILE: $f ====="; ls -l "$f"; head -c 7000 "$f"; echo; fi
                done
                echo '===== smart partner extracted MAML samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_companion
                n=0
                for d in "$base"/maml/*; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== PARTNER DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  for name in description.xml editConfig; do
                    f="$d/$name"
                    if [ -f "$f" ]; then echo "===== FILE: $f ====="; head -c 7000 "$f"; echo; fi
                  done
                  if [ -e "$d/rearscreen" ]; then
                    echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"
                    unzip -l "$d/rearscreen" 2>&1 | head -45
                  fi
                done
                echo '===== smart partner MTZ archives ====='
                n=0
                for f in "$base"/tasks/*.mtz; do
                  [ -f "$f" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== MTZ: $f ====="; ls -l "$f"
                  unzip -l "$f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }f" ]; then
                  ls -l "${'"
                  grep -E '"(categoryName|type|resType|resId|priority|bindApp|bindAppVersion|isPreset|isMigrated|mtzPath|appIconPath|previewLightPath|previewDarkPath)"' "$f" | head -180
                fi
                echo '===== subscreen registration config candidates ====='
                for f in /data/system/theme_magic/users/0/subscreencenter/config/appInfo.json /data/system/theme_magic/users/0/subscreencenter/config/widget.json; do
                  if [ -f "$f" ]; then echo "===== FILE: $f ====="; ls -l "$f"; head -c 7000 "$f"; echo; fi
                done
                echo '===== smart partner extracted MAML samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_companion
                n=0
                for d in "$base"/maml/*; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== PARTNER DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  for name in description.xml editConfig; do
                    f="$d/$name"
                    if [ -f "$f" ]; then echo "===== FILE: $f ====="; head -c 7000 "$f"; echo; fi
                  done
                  if [ -e "$d/rearscreen" ]; then
                    echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"
                    unzip -l "$d/rearscreen" 2>&1 | head -45
                  fi
                done
                echo '===== smart partner MTZ archives ====='
                n=0
                for f in "$base"/tasks/*.mtz; do
                  [ -f "$f" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== MTZ: $f ====="; ls -l "$f"
                  unzip -l "$f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }f"
                  grep -E '"(categoryName|type|resType|resId|priority|bindApp|bindAppVersion|isPreset|isMigrated|mtzPath|appIconPath|previewLightPath|previewDarkPath)"' "${'" | head -180
                fi
                echo '===== subscreen registration config candidates ====='
                for f in /data/system/theme_magic/users/0/subscreencenter/config/appInfo.json /data/system/theme_magic/users/0/subscreencenter/config/widget.json; do
                  if [ -f "$f" ]; then echo "===== FILE: $f ====="; ls -l "$f"; head -c 7000 "$f"; echo; fi
                done
                echo '===== smart partner extracted MAML samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_companion
                n=0
                for d in "$base"/maml/*; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== PARTNER DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  for name in description.xml editConfig; do
                    f="$d/$name"
                    if [ -f "$f" ]; then echo "===== FILE: $f ====="; head -c 7000 "$f"; echo; fi
                  done
                  if [ -e "$d/rearscreen" ]; then
                    echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"
                    unzip -l "$d/rearscreen" 2>&1 | head -45
                  fi
                done
                echo '===== smart partner MTZ archives ====='
                n=0
                for f in "$base"/tasks/*.mtz; do
                  [ -f "$f" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== MTZ: $f ====="; ls -l "$f"
                  unzip -l "$f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }f" | head -180
                fi
                echo '===== subscreen registration config candidates ====='
                for f in /data/system/theme_magic/users/0/subscreencenter/config/appInfo.json /data/system/theme_magic/users/0/subscreencenter/config/widget.json; do
                  if [ -f "${'" ]; then echo "===== FILE: $f ====="; ls -l "$f"; head -c 7000 "$f"; echo; fi
                done
                echo '===== smart partner extracted MAML samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_companion
                n=0
                for d in "$base"/maml/*; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== PARTNER DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  for name in description.xml editConfig; do
                    f="$d/$name"
                    if [ -f "$f" ]; then echo "===== FILE: $f ====="; head -c 7000 "$f"; echo; fi
                  done
                  if [ -e "$d/rearscreen" ]; then
                    echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"
                    unzip -l "$d/rearscreen" 2>&1 | head -45
                  fi
                done
                echo '===== smart partner MTZ archives ====='
                n=0
                for f in "$base"/tasks/*.mtz; do
                  [ -f "$f" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== MTZ: $f ====="; ls -l "$f"
                  unzip -l "$f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }f" ]; then echo "===== FILE: ${' ====="; ls -l "$f"; head -c 7000 "$f"; echo; fi
                done
                echo '===== smart partner extracted MAML samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_companion
                n=0
                for d in "$base"/maml/*; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== PARTNER DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  for name in description.xml editConfig; do
                    f="$d/$name"
                    if [ -f "$f" ]; then echo "===== FILE: $f ====="; head -c 7000 "$f"; echo; fi
                  done
                  if [ -e "$d/rearscreen" ]; then
                    echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"
                    unzip -l "$d/rearscreen" 2>&1 | head -45
                  fi
                done
                echo '===== smart partner MTZ archives ====='
                n=0
                for f in "$base"/tasks/*.mtz; do
                  [ -f "$f" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== MTZ: $f ====="; ls -l "$f"
                  unzip -l "$f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }f ====="; ls -l "${'"; head -c 7000 "$f"; echo; fi
                done
                echo '===== smart partner extracted MAML samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_companion
                n=0
                for d in "$base"/maml/*; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== PARTNER DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  for name in description.xml editConfig; do
                    f="$d/$name"
                    if [ -f "$f" ]; then echo "===== FILE: $f ====="; head -c 7000 "$f"; echo; fi
                  done
                  if [ -e "$d/rearscreen" ]; then
                    echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"
                    unzip -l "$d/rearscreen" 2>&1 | head -45
                  fi
                done
                echo '===== smart partner MTZ archives ====='
                n=0
                for f in "$base"/tasks/*.mtz; do
                  [ -f "$f" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== MTZ: $f ====="; ls -l "$f"
                  unzip -l "$f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }f"; head -c 7000 "${'"; echo; fi
                done
                echo '===== smart partner extracted MAML samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_companion
                n=0
                for d in "$base"/maml/*; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== PARTNER DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  for name in description.xml editConfig; do
                    f="$d/$name"
                    if [ -f "$f" ]; then echo "===== FILE: $f ====="; head -c 7000 "$f"; echo; fi
                  done
                  if [ -e "$d/rearscreen" ]; then
                    echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"
                    unzip -l "$d/rearscreen" 2>&1 | head -45
                  fi
                done
                echo '===== smart partner MTZ archives ====='
                n=0
                for f in "$base"/tasks/*.mtz; do
                  [ -f "$f" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== MTZ: $f ====="; ls -l "$f"
                  unzip -l "$f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }f"; echo; fi
                done
                echo '===== smart partner extracted MAML samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_companion
                n=0
                for d in "${'"/maml/*; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== PARTNER DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  for name in description.xml editConfig; do
                    f="$d/$name"
                    if [ -f "$f" ]; then echo "===== FILE: $f ====="; head -c 7000 "$f"; echo; fi
                  done
                  if [ -e "$d/rearscreen" ]; then
                    echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"
                    unzip -l "$d/rearscreen" 2>&1 | head -45
                  fi
                done
                echo '===== smart partner MTZ archives ====='
                n=0
                for f in "$base"/tasks/*.mtz; do
                  [ -f "$f" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== MTZ: $f ====="; ls -l "$f"
                  unzip -l "$f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }base"/maml/*; do
                  [ -d "${'" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== PARTNER DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  for name in description.xml editConfig; do
                    f="$d/$name"
                    if [ -f "$f" ]; then echo "===== FILE: $f ====="; head -c 7000 "$f"; echo; fi
                  done
                  if [ -e "$d/rearscreen" ]; then
                    echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"
                    unzip -l "$d/rearscreen" 2>&1 | head -45
                  fi
                done
                echo '===== smart partner MTZ archives ====='
                n=0
                for f in "$base"/tasks/*.mtz; do
                  [ -f "$f" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== MTZ: $f ====="; ls -l "$f"
                  unzip -l "$f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }d" ] || continue
                  n=$((n+1)); [ "${'" -le 2 ] || break
                  echo "===== PARTNER DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  for name in description.xml editConfig; do
                    f="$d/$name"
                    if [ -f "$f" ]; then echo "===== FILE: $f ====="; head -c 7000 "$f"; echo; fi
                  done
                  if [ -e "$d/rearscreen" ]; then
                    echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"
                    unzip -l "$d/rearscreen" 2>&1 | head -45
                  fi
                done
                echo '===== smart partner MTZ archives ====='
                n=0
                for f in "$base"/tasks/*.mtz; do
                  [ -f "$f" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== MTZ: $f ====="; ls -l "$f"
                  unzip -l "$f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }n" -le 2 ] || break
                  echo "===== PARTNER DIR: ${' ====="
                  ls -la "$d" 2>&1 | head -40
                  for name in description.xml editConfig; do
                    f="$d/$name"
                    if [ -f "$f" ]; then echo "===== FILE: $f ====="; head -c 7000 "$f"; echo; fi
                  done
                  if [ -e "$d/rearscreen" ]; then
                    echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"
                    unzip -l "$d/rearscreen" 2>&1 | head -45
                  fi
                done
                echo '===== smart partner MTZ archives ====='
                n=0
                for f in "$base"/tasks/*.mtz; do
                  [ -f "$f" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== MTZ: $f ====="; ls -l "$f"
                  unzip -l "$f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }d ====="
                  ls -la "${'" 2>&1 | head -40
                  for name in description.xml editConfig; do
                    f="$d/$name"
                    if [ -f "$f" ]; then echo "===== FILE: $f ====="; head -c 7000 "$f"; echo; fi
                  done
                  if [ -e "$d/rearscreen" ]; then
                    echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"
                    unzip -l "$d/rearscreen" 2>&1 | head -45
                  fi
                done
                echo '===== smart partner MTZ archives ====='
                n=0
                for f in "$base"/tasks/*.mtz; do
                  [ -f "$f" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== MTZ: $f ====="; ls -l "$f"
                  unzip -l "$f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }d" 2>&1 | head -40
                  for name in description.xml editConfig; do
                    f="${'/$name"
                    if [ -f "$f" ]; then echo "===== FILE: $f ====="; head -c 7000 "$f"; echo; fi
                  done
                  if [ -e "$d/rearscreen" ]; then
                    echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"
                    unzip -l "$d/rearscreen" 2>&1 | head -45
                  fi
                done
                echo '===== smart partner MTZ archives ====='
                n=0
                for f in "$base"/tasks/*.mtz; do
                  [ -f "$f" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== MTZ: $f ====="; ls -l "$f"
                  unzip -l "$f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }d/${'"
                    if [ -f "$f" ]; then echo "===== FILE: $f ====="; head -c 7000 "$f"; echo; fi
                  done
                  if [ -e "$d/rearscreen" ]; then
                    echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"
                    unzip -l "$d/rearscreen" 2>&1 | head -45
                  fi
                done
                echo '===== smart partner MTZ archives ====='
                n=0
                for f in "$base"/tasks/*.mtz; do
                  [ -f "$f" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== MTZ: $f ====="; ls -l "$f"
                  unzip -l "$f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }name"
                    if [ -f "${'" ]; then echo "===== FILE: $f ====="; head -c 7000 "$f"; echo; fi
                  done
                  if [ -e "$d/rearscreen" ]; then
                    echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"
                    unzip -l "$d/rearscreen" 2>&1 | head -45
                  fi
                done
                echo '===== smart partner MTZ archives ====='
                n=0
                for f in "$base"/tasks/*.mtz; do
                  [ -f "$f" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== MTZ: $f ====="; ls -l "$f"
                  unzip -l "$f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }f" ]; then echo "===== FILE: ${' ====="; head -c 7000 "$f"; echo; fi
                  done
                  if [ -e "$d/rearscreen" ]; then
                    echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"
                    unzip -l "$d/rearscreen" 2>&1 | head -45
                  fi
                done
                echo '===== smart partner MTZ archives ====='
                n=0
                for f in "$base"/tasks/*.mtz; do
                  [ -f "$f" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== MTZ: $f ====="; ls -l "$f"
                  unzip -l "$f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }f ====="; head -c 7000 "${'"; echo; fi
                  done
                  if [ -e "$d/rearscreen" ]; then
                    echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"
                    unzip -l "$d/rearscreen" 2>&1 | head -45
                  fi
                done
                echo '===== smart partner MTZ archives ====='
                n=0
                for f in "$base"/tasks/*.mtz; do
                  [ -f "$f" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== MTZ: $f ====="; ls -l "$f"
                  unzip -l "$f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }f"; echo; fi
                  done
                  if [ -e "${'/rearscreen" ]; then
                    echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"
                    unzip -l "$d/rearscreen" 2>&1 | head -45
                  fi
                done
                echo '===== smart partner MTZ archives ====='
                n=0
                for f in "$base"/tasks/*.mtz; do
                  [ -f "$f" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== MTZ: $f ====="; ls -l "$f"
                  unzip -l "$f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }d/rearscreen" ]; then
                    echo "===== REARSCREEN RESOURCE ====="; ls -ld "${'/rearscreen"
                    unzip -l "$d/rearscreen" 2>&1 | head -45
                  fi
                done
                echo '===== smart partner MTZ archives ====='
                n=0
                for f in "$base"/tasks/*.mtz; do
                  [ -f "$f" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== MTZ: $f ====="; ls -l "$f"
                  unzip -l "$f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }d/rearscreen"
                    unzip -l "${'/rearscreen" 2>&1 | head -45
                  fi
                done
                echo '===== smart partner MTZ archives ====='
                n=0
                for f in "$base"/tasks/*.mtz; do
                  [ -f "$f" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== MTZ: $f ====="; ls -l "$f"
                  unzip -l "$f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }d/rearscreen" 2>&1 | head -45
                  fi
                done
                echo '===== smart partner MTZ archives ====='
                n=0
                for f in "${'"/tasks/*.mtz; do
                  [ -f "$f" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== MTZ: $f ====="; ls -l "$f"
                  unzip -l "$f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }base"/tasks/*.mtz; do
                  [ -f "${'" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== MTZ: $f ====="; ls -l "$f"
                  unzip -l "$f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }f" ] || continue
                  n=$((n+1)); [ "${'" -le 2 ] || break
                  echo "===== MTZ: $f ====="; ls -l "$f"
                  unzip -l "$f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }n" -le 2 ] || break
                  echo "===== MTZ: ${' ====="; ls -l "$f"
                  unzip -l "$f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }f ====="; ls -l "${'"
                  unzip -l "$f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }f"
                  unzip -l "${'" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "$base"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }f" 2>&1 | head -65
                done
                echo '===== AI app extracted samples ====='
                base=/storage/emulated/0/Android/data/com.android.thememanager/files/MIUI/.ai_app
                n=0
                for d in "${'"/*_extracted; do
                  [ -d "$d" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }base"/*_extracted; do
                  [ -d "${'" ] || continue
                  n=$((n+1)); [ "$n" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }d" ] || continue
                  n=$((n+1)); [ "${'" -le 2 ] || break
                  echo "===== AI APP DIR: $d ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }n" -le 2 ] || break
                  echo "===== AI APP DIR: ${' ====="
                  ls -la "$d" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }d ====="
                  ls -la "${'" 2>&1 | head -40
                  if [ -f "$d/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }d" 2>&1 | head -40
                  if [ -f "${'/description.xml" ]; then echo "===== DESCRIPTION: $d/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }d/description.xml" ]; then echo "===== DESCRIPTION: ${'/description.xml ====="; head -c 7000 "$d/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }d/description.xml ====="; head -c 7000 "${'/description.xml"; echo; fi
                  if [ -e "$d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }d/description.xml"; echo; fi
                  if [ -e "${'/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "$d/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }d/rearscreen" ]; then echo "===== REARSCREEN RESOURCE ====="; ls -ld "${'/rearscreen"; unzip -l "$d/rearscreen" 2>&1 | head -45; fi
                done
            }d/rearscreen"; unzip -l "${'/rearscreen" 2>&1 | head -45; fi
                done
            }d/rearscreen" 2>&1 | head -45; fi
                done
            """.trimIndent(),
            "card_catalog_files" to """
                echo '===== known rear-screen catalog files ====='
                for f in /system/media/rearscreen/appcard/default/rearScreen.json /product/media/rearscreen/appcard/default/rearScreen.json; do
                  if [ -f "${'$'}f" ]; then ls -l "${'$'}f"; else echo "NOT_FOUND_OR_NOT_ACCESSIBLE: ${'$'}f"; fi
                done
                echo '===== appInfo candidates ====='
                find /data/system/theme_magic /data/user/0/com.xiaomi.subscreencenter /data/user/0/com.android.thememanager -maxdepth 6 -type f \( -iname '*appInfo*.json' -o -iname '*rearScreen*.json' -o -iname '*widget*.json' \) -print 2>/dev/null | head -200
            """.trimIndent()
    )

    /** Runs every read-only probe in a stable order and keeps failures visible in the report. */
    suspend fun runAll(
        context: Context,
        backend: RearPrivilegeBackend
    ): String {
        val order = listOf(
            "miui_properties",
            "system_packages",
            "target_package_details",
            "subscreen_components",
            "theme_manager_components",
            "binder_services",
            "card_storage_paths",
            "card_catalog_files",
            "card_sample_inspection",
            "theme_manager_storage",
            "display_service"
        )
        val labels = mapOf(
            "miui_properties" to "HyperOS 与设备属性",
            "system_packages" to "相关系统包",
            "target_package_details" to "关键系统包详情",
            "subscreen_components" to "背屏中心组件与权限",
            "theme_manager_components" to "主题管理器组件与权限",
            "binder_services" to "Binder 系统服务",
            "card_storage_paths" to "系统卡片资源目录",
            "card_catalog_files" to "卡片清单与登记文件",
            "card_sample_inspection" to "系统卡片样本结构与清单内容",
            "theme_manager_storage" to "主题管理器存储目录",
            "display_service" to "双屏与 Display 状态"
        )
        if (backend == RearPrivilegeBackend.SHIZUKU) {
            // One binding for the complete batch avoids service teardown between probes.
            return runShizuku(context) { service ->
                val raw = service.runDiagnostics(order.joinToString(","))
                val sections = raw.split(Regex("(?=\\n\\n===== )"))
                val byId = sections.mapNotNull { section ->
                    Regex("===== ([a-z_]+) =====").find(section)?.groupValues?.get(1)?.let { it to section }
                }.toMap()
                buildString {
                    order.forEach { id ->
                        append("\n\n===== ").append(labels[id] ?: id).append(" [").append(id).append("] =====\n")
                        val section = byId[id]
                        append(section?.substringAfter("===== ${id} =====")?.trimStart()
                            ?: "诊断服务未返回该项目；请检查 UserService 输出。")
                    }
                }.take(420_000)
            }
        }
        val report = StringBuilder()
        for (id in order) {
            report.append("\n\n===== ").append(labels[id] ?: id).append(" [").append(id).append("] =====\n")
            val section = runCatching { run(context, backend, id) }
                .getOrElse { "探测失败：${it.message ?: it.javaClass.simpleName}" }
            report.append(section.take(48_000))
        }
        return report.toString().take(420_000)
    }

    suspend fun run(
        context: Context,
        backend: RearPrivilegeBackend,
        diagnosticId: String
    ): String {
        require(diagnosticId in commands) { "不支持的诊断项目" }
        return when (backend) {
            RearPrivilegeBackend.ROOT -> withContext(Dispatchers.IO) {
                val process = ProcessBuilder("su", "-c", commands.getValue(diagnosticId))
                    .redirectErrorStream(true).start()
                val output = StringBuilder()
                val reader = Thread {
                    process.inputStream.bufferedReader().use { stream ->
                        val buffer = CharArray(4096)
                        var kept = 0
                        while (true) {
                            val count = stream.read(buffer)
                            if (count < 0) break
                            val appendCount = minOf(count, 48_000 - kept)
                            if (appendCount > 0) {
                                synchronized(output) { output.append(buffer, 0, appendCount) }
                                kept += appendCount
                            }
                        }
                    }
                }.apply { isDaemon = true; start() }
                val finished = process.waitFor(30, java.util.concurrent.TimeUnit.SECONDS)
                if (!finished) process.destroyForcibly()
                reader.join(2_000)
                check(finished) { "Root 诊断超时" }
                val result = synchronized(output) { output.toString() }
                check(process.exitValue() == 0 || result.isNotBlank()) { "Root 诊断命令执行失败" }
                result
            }
            RearPrivilegeBackend.SHIZUKU -> runShizuku(context)
                { service -> service.runDiagnostic(diagnosticId) }
        }
    }

    private suspend fun runShizuku(
        context: Context,
        action: (IRearShellService) -> String
    ): String = suspendCancellableCoroutine { continuation ->
        if (!Shizuku.pingBinder()) {
            continuation.resumeWithException(IllegalStateException("Shizuku 服务未连接"))
            return@suspendCancellableCoroutine
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            continuation.resumeWithException(SecurityException("HyperCat 尚未获得 Shizuku 授权"))
            return@suspendCancellableCoroutine
        }
        val args = Shizuku.UserServiceArgs(ComponentName(context, RearShellUserService::class.java))
            .daemon(false)
            .processNameSuffix("rear-diagnostics")
            .tag("hypercat-rear-diagnostics")
            .version(1)
        lateinit var connection: ServiceConnection
        connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val service = IRearShellService.Stub.asInterface(binder)
                if (service == null) {
                    if (continuation.isActive) continuation.resumeWithException(IllegalStateException("Shizuku UserService Binder 无效"))
                    return
                }
                kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                    val result = runCatching { action(service) }
                    result.fold(
                        onSuccess = { if (continuation.isActive) continuation.resume(it) },
                        onFailure = { if (continuation.isActive) continuation.resumeWithException(it) }
                    )
                    runCatching { Shizuku.unbindUserService(args, connection, true) }
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                if (continuation.isActive) continuation.resumeWithException(IllegalStateException("Shizuku UserService 已断开"))
            }
        }
        continuation.invokeOnCancellation {
            runCatching { Shizuku.unbindUserService(args, connection, true) }
        }
        runCatching { Shizuku.bindUserService(args, connection) }
            .onFailure { if (continuation.isActive) continuation.resumeWithException(it) }
    }

}

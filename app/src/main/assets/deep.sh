# CarSound: глубокая проверка звука магнитолы. Только чтение — ничего не меняет.
# Каждый шаг ограничен по времени; ход пишется в .step, конец — в .done (приложение показывает ход и не ждёт вслепую).
B=/sdcard/Download/CarSound_DSP
D=$B/deep
R=$B/CarSound_DSP_report.txt
MODE="$1"; P="$2"
# названия DSP/звуковых чипов магнитол (AKM, NXP, ST, ROHM, ADI, Cirrus, TI, Princeton, JRC, Silicon Labs, Tensilica)
CH='AK77[0-9][0-9]|AK76[0-9][0-9]|AK75[0-9][0-9]|AK4[0-9][0-9][0-9]|TEF66[0-9][0-9]|SAF77[0-9][0-9]|SAF36[0-9][0-9]|DIRANA|TDA74[0-9][0-9]|TDA77[0-9][0-9]|TDA75[0-9][0-9]|FDA80[0-9]|BD37[0-9][0-9][0-9]|BD34[0-9][0-9][0-9]|BU321[0-9][0-9]|ADAU1[0-9][0-9][0-9]|SIGMADSP|CS4[78]L[0-9][0-9]|CS48[0-9][0-9]|TAS[35][0-9][0-9][0-9]|PT231[0-9]|PT232[0-9]|NJW11[0-9][0-9]|ASP37[0-9][0-9]|SI479[0-9][0-9]|HIFI4|TENSILICA|R2A1[0-9][0-9][0-9][0-9]'
# сводка обычным текстом — читается без распаковки; собирается и если архив не получился, и после остановки
report() {
  { cat /data/local/tmp/cs_deep_app.txt 2>/dev/null
    echo; echo "=== Система (оболочка) ==="; cat "$D/00_id.txt" 2>/dev/null
    echo; echo "=== Свойства прошивки (выборка) ==="; grep -iE 'product|board|platform|hardware|display.id|fingerprint|version.release|version.sdk|mcu|can|dsp|audio|akm|fyt|syu|car' "$D/props.txt" 2>/dev/null | head -n 250
    echo; echo "=== Шина I2C ==="; cat "$D/i2c.txt" 2>/dev/null
    echo; echo "=== Шина SPI ==="; cat "$D/spi.txt" 2>/dev/null
    echo; echo "=== Звуковые карты ==="; head -n 120 "$D/asound.txt" 2>/dev/null
    echo; echo "=== Регуляторы микшера (tinymix) ==="; head -n 300 "$D/tinymix.txt" 2>/dev/null
    echo; echo "=== Кто держит порты (MCU / I2C / SPI) ==="; head -n 120 "$D/fds.txt" 2>/dev/null
    echo; echo "=== Службы ==="; grep -iE 'audio|dsp|akm|car|mcu|sound|eq' "$D/services.txt" 2>/dev/null | head -n 80; grep -iE 'audio|dsp|car|vehicle' "$D/lshal.txt" 2>/dev/null | head -n 60
    echo; echo "=== Выходы звука ==="; grep -iE 'Output thread|Sample rate|Channel count|Channel mask|Output devices|HAL format' "$D/audio_flinger.txt" 2>/dev/null | head -n 100
    for a in "$D"/app_*; do [ -d "$a" ] || continue
      echo; echo "=== Приложение ${a##*/app_} ==="; grep -E 'versionName|versionCode|codePath|flags=|Activity|Service|Receiver|Provider|permission' "$a/dumpsys.txt" 2>/dev/null | head -n 120
      echo "--- файлы приложения ---"; ls -lR "$a" 2>/dev/null | head -n 150
      echo "--- настройки (shared_prefs) ---"; cat "$a"/data/shared_prefs/*.xml "$a"/data_de/shared_prefs/*.xml 2>/dev/null | head -n 400
      for db in "$a"/data/databases/*.db; do [ -f "$db" ] && { echo "--- база ${db##*/} (строки) ---"; strings "$db" 2>/dev/null | head -n 120; }; done
    done
    echo; echo "=== Службы магнитолы: взятые APK/JAR ==="; cat "$D/svc/list.txt" 2>/dev/null
    echo; echo "=== APK, не взятые в архив ==="; head -n 80 "$D/apk_skipped.txt" 2>/dev/null
    echo; echo "=== Файлы прошивки про звук ==="; head -n 200 "$D/files.txt" 2>/dev/null
    echo; echo "=== Библиотеки с упоминанием AKM ==="; cat "$D/akm_mentions.txt" 2>/dev/null
    echo; echo "=== Библиотеки с упоминанием других DSP-чипов ==="; cat "$D/chip_mentions.txt" 2>/dev/null
    echo; echo "=== Чипы по названиям (сколько раз встречаются) ==="; grep -ohiE "$CH" -r "$D/fw" "$D"/app_* "$D/i2c.txt" "$D/dmesg.txt" "$D/props.txt" 2>/dev/null | tr a-z A-Z | sort | uniq -c | sort -rn | head -n 20
    echo; echo "=== Ядро (dmesg, выборка) ==="; tail -n 200 "$D/dmesg.txt" 2>/dev/null
    echo; echo "=== Журнал (logcat, выборка) ==="; tail -n 300 "$D/logcat.txt" 2>/dev/null
  } > "$R" 2>/dev/null; chmod 666 "$R" 2>/dev/null
}
if [ "$MODE" = "--report" ]; then report; exit 0; fi
rm -rf "$D"; mkdir -p "$D"
T="timeout 45"
step() { echo "$1" > "$D/.step"; }
step "1/9 · система и шина I²C"
{ echo "== id"; id; echo "== uname"; uname -a; } > "$D/00_id.txt" 2>&1
getprop > "$D/props.txt" 2>&1
for d in /sys/bus/i2c/devices/*; do echo "$(basename $d) name=$(cat $d/name 2>/dev/null) drv=$(basename $(readlink $d/driver 2>/dev/null) 2>/dev/null)"; done > "$D/i2c.txt" 2>&1
for d in /sys/bus/spi/devices/*; do echo "$(basename $d) $(cat $d/modalias 2>/dev/null)"; done > "$D/spi.txt" 2>&1
ls -l /dev > "$D/dev.txt" 2>&1
cat /proc/asound/cards /proc/asound/pcm > "$D/asound.txt" 2>&1
$T tinymix > "$D/tinymix.txt" 2>&1
step "2/9 · кто держит порты MCU"
for p in /proc/[0-9]*; do n=$(cat $p/cmdline 2>/dev/null | tr '\0' ' '); for f in $p/fd/*; do l=$(readlink $f 2>/dev/null); case "$l" in *tty*|*i2c*|*spi*|*dsp*|*akm*|*mcu*|*serial*) echo "$(basename $p) [$n] -> $l";; esac; done; done > "$D/fds.txt" 2>&1
ps -A > "$D/ps.txt" 2>&1
step "3/9 · службы и звук Android"
$T service list > "$D/services.txt" 2>&1
$T lshal > "$D/lshal.txt" 2>&1
$T dumpsys media.audio_flinger > "$D/audio_flinger.txt" 2>&1
$T dumpsys audio > "$D/audio.txt" 2>&1
step "4/9 · журналы"
$T dmesg 2>/dev/null | grep -iE 'akm|ak7|ak4|dsp|i2c|spi|mcu|tty|tda|tef|saf7|bd37|adau|sigma|cs4|tas|snd|audio|amp' | tail -n 1200 > "$D/dmesg.txt"
$T logcat -d -b main -b system 2>/dev/null | grep -iE 'akm|ak7|dsp|mcu|serial|audio_setting' | tail -n 3000 > "$D/logcat.txt"
step "5/9 · DSP-приложения и их настройки"
# APK — только тех, что про звук: DSP, EQ, настройки, службы (весь архив — до ~140 МБ, чтобы влез на форум). Раньше брались APK всех
# android.car.app* (видео, лаунчер, ТВ…) — архив выходил под 300 МБ, а нужное (служба магнитолы) в него не попадало
AP='dsp|eq|audio|sound|amp|setting|factory|server|service|helper|syu|mcu|microntek|hct|curve'
TOT=0; CAP=146800640
for p in $P; do
  mkdir -p "$D/app_$p"
  if echo "$p" | grep -qiE "$AP"; then
    for a in $(pm path $p | sed 's/package://'); do s=$(stat -c %s "$a" 2>/dev/null); s=${s:-0}
      if [ $((TOT + s)) -le $CAP ]; then cp "$a" "$D/app_$p/" 2>/dev/null && TOT=$((TOT + s)); else echo "$p $a $s (лимит архива)" >> "$D/apk_skipped.txt"; fi; done
  else for a in $(pm path $p | sed 's/package://'); do echo "$p $a (не про звук)" >> "$D/apk_skipped.txt"; done; fi
  $T dumpsys package $p > "$D/app_$p/dumpsys.txt" 2>&1
  cp -r /data/data/$p "$D/app_$p/data" 2>/dev/null
  cp -r /data/user_de/0/$p "$D/app_$p/data_de" 2>/dev/null
  cp -r /sdcard/Android/data/$p "$D/app_$p/sdcard" 2>/dev/null
done
# службы магнитолы, которые держат чип (android.car.server, vdspservice, dsphelper, com.syu.ms, tw.service…): их APK/JAR — из памяти
# процесса. Именно там видно, как служба превращает команду приложения в запись в чип
mkdir -p "$D/svc"
for pp in /proc/[0-9]*; do n=$(cat $pp/cmdline 2>/dev/null | tr '\0' ' ' | cut -c1-120)
  echo "$n" | grep -qiE 'car\.server|carservice|car_service|vdsp|dsphelper|dspservice|syu\.ms|tw\.service|microntek|mcuservice|canbus|audioserver' || continue
  for f in $(grep -oE '/[^ ]+\.(apk|jar)' $pp/maps 2>/dev/null | sort -u | grep -viE '/framework/|/apex/|/data/app/.*app\.carsound'); do
    [ -f "$D/svc/${f##*/}" ] && continue; s=$(stat -c %s "$f" 2>/dev/null); s=${s:-0}
    if [ $((TOT + s)) -le $CAP ]; then cp "$f" "$D/svc/" 2>/dev/null && TOT=$((TOT + s)) && echo "${pp##*/} [$n] $f" >> "$D/svc/list.txt"; else echo "служба $f $s (лимит архива)" >> "$D/apk_skipped.txt"; fi
  done; done
step "6/9 · файлы прошивки про звук"
for r in /vendor/etc /vendor/firmware /vendor/lib/hw /vendor/lib64/hw /odm/etc /system/etc /product/etc /system_ext/etc /oem; do $T find $r -maxdepth 4 2>/dev/null; done | grep -iE 'akm|ak77|ak76|ak75|ak4[0-9]|dsp|sound_effect|audio_effect|audio_param|audio_policy|mixer_paths|audio_device|eq_|_eq\.|mcu|tef66|saf77|saf36|dirana|tda74|tda75|tda77|fda80|bd37|bd34|bu321|adau|sigma|cs47|cs48|tas[35][0-9]|pt231|pt232|njw11|asp37|si479|hifi|tensilica|amp_|_amp\.' > "$D/files.txt" 2>&1
mkdir -p "$D/fw"
while read f; do [ -f "$f" ] || continue; s=$(stat -c %s "$f" 2>/dev/null); [ "${s:-0}" -lt 3000000 ] && cp "$f" "$D/fw/$(echo $f | tr '/' '_')" 2>/dev/null; done < "$D/files.txt"
step "7/9 · библиотеки с упоминанием DSP-чипов"
# только .so и программы небольшого размера в каталогах вендора — без перебора гигабайт приложений
for r in /vendor/lib64 /vendor/lib /vendor/lib64/hw /vendor/lib/hw /vendor/bin /vendor/bin/hw /system/lib64 /system/lib; do $T find $r -maxdepth 1 -type f -size -8000k 2>/dev/null; done > "$D/.libs"
$T xargs grep -laiE 'AK77[0-9][0-9]|AK76[0-9][0-9]|ak7738|ak7604|akm_dsp|akmdsp' < "$D/.libs" 2>/dev/null | sort -u > "$D/akm_mentions.txt"
# другие семейства чипов магнитол (NXP, ST, ROHM, ADI, Cirrus, TI, Princeton, JRC, Silicon Labs…) — для неизвестных магнитол
$T xargs grep -laiE "$CH" < "$D/.libs" 2>/dev/null | sort -u > "$D/chip_mentions.txt"
cat "$D/akm_mentions.txt" "$D/chip_mentions.txt" 2>/dev/null | sort -u | head -n 60 | while read f; do s=$(stat -c %s "$f" 2>/dev/null); [ "${s:-0}" -lt 8000000 ] && cp "$f" "$D/fw/$(echo $f | tr '/' '_')" 2>/dev/null; done
step "8/9 · сводка и упаковка"
report
# архив теперь пакует само приложение в ZIP (tgz от root другие приложения не видят при отправке)
rm -f "$B/deep.tgz"
chmod -R 777 "$D" 2>/dev/null
step "9/9 · готово"
rm -f /data/local/tmp/cs_deep.pid
{ echo "SIZE 0"
  echo "TXT $(stat -c %s $R 2>/dev/null)"
  echo "AKM_FILES $(wc -l < $D/akm_mentions.txt)"
  grep -ohiE "$CH" -r "$D/fw" "$D"/app_* "$D/i2c.txt" "$D/dmesg.txt" "$D/props.txt" 2>/dev/null | tr a-z A-Z | sort | uniq -c | sort -rn | head -8 | sed 's/^/CHIP /'; } > "$D/.result"
echo done > "$D/.done"

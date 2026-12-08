#!/system/bin/sh
# DSP (app.carsound): будит обработку после сна магнитолы.
# Магнитолы (FYT и др.) при выключении зажигания закрывают сторонние приложения насовсем, а после сна не шлют «включение» —
# само приложение проснуться не может. Этот скрипт работает от имени оболочки (через Shizuku, который сон переживает):
# заметил, что магнитола спала, — и если обработка была включена (файл .on), а службы нет, — будит её.
# Ещё он сторож удаления: приложение меняло регуляторы родного DSP (файл возврата dsp_restore.sh) — если приложение удалят,
# скрипт вернёт их к заводским (удалённое приложение само уже ничего сделать не может) и уберёт за собой файлы.
# Один экземпляр; ничего не держит включённым (sleep не мешает магнитоле уснуть). Нет ни флага, ни файла возврата — выходит.
V=2
D=/data/local/tmp/dsp_wake
R=/data/local/tmp/dsp_restore.sh
# уже работает (номер процесса мог достаться чужому — сверяем по имени скрипта)
p=$(cat $D.pid 2>/dev/null)
if [ -n "$p" ] && grep -q dsp_wake "/proc/$p/cmdline" 2>/dev/null; then exit 0; fi
echo $$ > $D.pid
echo $V > $D.ver
up() { u=$(cat /proc/uptime); echo "${u%%.*}"; }
svc() { dumpsys activity services app.carsound/.EngineService 2>/dev/null | grep -q "ServiceRecord"; }
# приложения нет (проверка дважды: при загрузке pm может на миг не ответить)
gone() { [ -z "$(pm path app.carsound 2>/dev/null)" ] && sleep 3 && [ -z "$(pm path app.carsound 2>/dev/null)" ]; }
bye() { [ -f $R ] && sh $R >/dev/null 2>&1; rm -f $R $D.on $D.ver $D.sh; }
a=$(up); n=0
while :; do
  sleep 3
  [ -f $D.on ] || [ -f $R ] || break
  n=$((n + 1))
  # раз в минуту, если есть что возвращать: приложение удалили — вернуть регуляторы родного DSP и выйти
  if [ $((n % 20)) -eq 0 ] && [ -f $R ] && gone; then bye; break; fi
  b=$(up)
  # прошло 3 с, а время с включения ушло вперёд больше чем на 20 с — магнитола спала
  if [ $((b - a)) -gt 20 ]; then
    sleep 4
    # приложение удалили — вернуть регуляторы (если есть что) и выйти
    if gone; then bye; break; fi
    if [ -f $D.on ] && ! svc; then
      am broadcast -a app.carsound.WAKE -n app.carsound/.BootReceiver -f 0x20 >/dev/null 2>&1
      sleep 5
      # служба так и не поднялась (Android не дал запустить её из фона) — открыть приложение, оно само уйдёт в фон
      if ! svc; then am start -n app.carsound/.MainActivity --ez bg true >/dev/null 2>&1; fi
    fi
  fi
  a=$(up)
done
rm -f $D.pid

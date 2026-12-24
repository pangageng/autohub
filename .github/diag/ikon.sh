#!/bin/bash
# Uji ikon Mirroring di Android Auto: hanya satu ikon Mirroring yang terdaftar, sesuai pilihan di Setelan.
L=diag/mirror-sentuh-log.txt
daftar() {
  echo "-- $1:" >> $L
  adb shell pm query-services -a androidx.car.app.CarAppService | tr -d '\r' | grep -oE "id.autohub.app/[.a-zA-Z]+|name=id.autohub.app.car.[A-Za-z]+" | sed 's/^/   resmi: /' >> $L
  adb shell pm query-services -a android.intent.action.MAIN -c com.google.android.gms.car.category.CATEGORY_PROJECTION | tr -d '\r' | grep -oE "name=id.autohub.app.car.[A-Za-z]+" | sed 's/^/   lama: /' >> $L
}
daftar "bawaan setelah dipasang"
for m in standar off multi; do
  adb shell am start -S -W -n id.autohub.app/.diag.DiagnosticActivity --es mode mirroricon --es ikon $m >/dev/null; sleep 3
  daftar "mode $m"
  adb shell pidof id.autohub.app >/dev/null || echo "proses AutoHub berhenti!" >> $L
done
adb logcat -d | grep "IKON-MIRROR" >> $L || true

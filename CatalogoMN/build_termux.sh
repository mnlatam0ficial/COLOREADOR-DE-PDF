#!/usr/bin/env bash
# ─────────────────────────────────────────────────────────────────────────────
#  Catálogo MN (app nativa 1.4) — compila el APK en Termux, sin Gradle.
#  Mismo método que Luis Agent: aapt2 + javac (--release 11) + d8 + apksigner.
#
#  Uso, dentro de la carpeta del proyecto:   bash build_termux.sh
#
#  Opcionales:
#    ANDROID_JAR=/ruta/android.jar        (si no está en las rutas de siempre)
#    KS=/ruta/llave.keystore KS_ALIAS=alias KS_PASS=clave
#    APKSIGNER=/ruta/apksigner
# ─────────────────────────────────────────────────────────────────────────────
set -euo pipefail

APP="CatalogoMN"
PAQUETE_DIR="com/mnlatam/catalogosmn"
MIN_SDK=28
TARGET_SDK=33

cd "$(dirname "$0")"
ROOT="$PWD"
WORK="$ROOT/build"; OUT="$WORK/out"; CLASSES="$WORK/classes"; DEX="$WORK/dex"

if [ -t 1 ]; then R=$'\e[31m'; V=$'\e[32m'; A=$'\e[33m'; N=$'\e[1m'; X=$'\e[0m'; else R=''; V=''; A=''; N=''; X=''; fi
paso()  { printf '\n%s== %s ==%s\n' "$N" "$1" "$X"; }
ok()    { printf '  %s✔%s %s\n' "$V" "$X" "$1"; }
aviso() { printf '  %s!%s %s\n' "$A" "$X" "$1"; }
die()   { printf '\n  %s✖ %s%s\n\n' "$R" "$1" "$X" >&2; exit 1; }
trap 'die "Falló en la línea $LINENO: $BASH_COMMAND
     Copia lo que salió arriba y pégamelo."' ERR

[ -f AndroidManifest.xml ] && [ -d java ] && [ -d res ] && [ -f assets/logo_portada.png ] \
  || die "Corre este script dentro de la carpeta del proyecto (donde está AndroidManifest.xml)."

# ─────────────────────────────────────────────────────────────────────────────
paso "0/6  Revisando herramientas"
# ─────────────────────────────────────────────────────────────────────────────
faltan=""
for t in aapt2 javac jar d8 zip unzip; do
  command -v "$t" >/dev/null 2>&1 || faltan="$faltan $t"
done
SIGNER="${APKSIGNER:-apksigner}"
command -v "$SIGNER" >/dev/null 2>&1 || [ -x "$SIGNER" ] || faltan="$faltan apksigner"
[ -z "$faltan" ] || die "Faltan:$faltan
     Lo básico:  pkg install -y openjdk-17 aapt aapt2 zip unzip   (openjdk-21 también sirve)
     (d8 y apksigner son los mismos que ya usas para compilar Luis Agent)"

buscar_android_jar() {
  local c reciente
  reciente="$( (ls -1d "$HOME"/android-sdk/platforms/android-*/android.jar 2>/dev/null || true) | sort -V | tail -n 1)"
  for c in "${ANDROID_JAR:-}" \
           "$HOME/android-equalizer/sdk/android-34/android.jar" \
           "$HOME/android-sdk/platforms/android-$TARGET_SDK/android.jar" \
           "$reciente" \
           "${PREFIX:-/data/data/com.termux/files/usr}/share/aapt/android.jar" \
           "$HOME/android.jar"; do
    if [ -n "$c" ] && [ -f "$c" ]; then echo "$c"; return 0; fi
  done
  return 1
}
PLATFORM="$(buscar_android_jar)" || die "No encontré android.jar.
     Indícalo así:  ANDROID_JAR=/ruta/android.jar bash build_termux.sh"
ok "android.jar : $PLATFORM"
ok "apksigner   : $(command -v "$SIGNER" 2>/dev/null || echo "$SIGNER")"

# Llave de firma: la de Luis Agent si existe (así Luis Agent puede leer tus precios).
# OJO: para ACTUALIZAR la app sin perder tus datos, firma siempre con la misma llave.
if [ -n "${KS:-}" ]; then
  KS_ALIAS="${KS_ALIAS:?Falta KS_ALIAS para tu llave}"
  KS_PASS="${KS_PASS:-android}"
elif [ -f "$HOME/.luis_agent/luis_agent.keystore" ]; then
  KS="$HOME/.luis_agent/luis_agent.keystore"; KS_ALIAS="${KS_ALIAS:-luisagent}"; KS_PASS="${KS_PASS:-android}"
else
  KS="$HOME/.catalogos_mn/catalogos.keystore"; KS_ALIAS="${KS_ALIAS:-catalogos}"; KS_PASS="${KS_PASS:-android}"
  if [ ! -f "$KS" ]; then
    command -v keytool >/dev/null 2>&1 || die "Falta keytool (viene con openjdk-17 u openjdk-21)."
    mkdir -p "$(dirname "$KS")"
    keytool -genkeypair -keystore "$KS" -storetype PKCS12 -storepass "$KS_PASS" \
      -alias "$KS_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Catalogos MN" >/dev/null 2>&1
    aviso "Llave nueva creada en $KS — respáldala: sin ella no podrás actualizar la app."
  fi
fi
[ -f "$KS" ] || die "No existe la llave: $KS"
ok "llave       : $KS ($KS_ALIAS)"

rm -rf "$WORK"
mkdir -p "$OUT" "$CLASSES" "$DEX"

# ─────────────────────────────────────────────────────────────────────────────
paso "1/6  Recursos (aapt2 compile)"
# ─────────────────────────────────────────────────────────────────────────────
aapt2 compile --dir res -o "$WORK/res.zip"
ok "res.zip"

# ─────────────────────────────────────────────────────────────────────────────
paso "2/6  Manifest + recursos + logo (aapt2 link)"
# ─────────────────────────────────────────────────────────────────────────────
aapt2 link -o "$OUT/base.apk" -I "$PLATFORM" --manifest AndroidManifest.xml \
  -R "$WORK/res.zip" -A assets --java "$WORK/gen" --auto-add-overlay \
  --min-sdk-version "$MIN_SDK" --target-sdk-version "$TARGET_SDK"
[ -f "$WORK/gen/$PAQUETE_DIR/R.java" ] || die "aapt2 no generó R.java"
listado="$(unzip -l "$OUT/base.apk")"
grep -q 'assets/logo_portada.png' <<<"$listado" || die "El logo no entró al APK (assets/logo_portada.png)"
ok "base.apk"

# ─────────────────────────────────────────────────────────────────────────────
paso "3/6  Compilando Java (javac --release 11)"
# ─────────────────────────────────────────────────────────────────────────────
find java "$WORK/gen" -name "*.java" > "$WORK/sources.txt"
# -parameters: con el javac de Java 21, sin esta opción d8 truena ("String.length() ... is null")
# en las clases anónimas (como AjustesActivity$1). Con Java 17 tampoco estorba.
javac -encoding UTF-8 --release 11 -parameters -nowarn -classpath "$PLATFORM" -d "$CLASSES" @"$WORK/sources.txt"
ok "$(find "$CLASSES" -name '*.class' | wc -l | tr -d ' ') clases"

# ─────────────────────────────────────────────────────────────────────────────
paso "4/6  Convirtiendo a DEX (d8)"
# ─────────────────────────────────────────────────────────────────────────────
jar cf "$WORK/classes-raw.jar" -C "$CLASSES" .
d8 --lib "$PLATFORM" --min-api "$MIN_SDK" --release --output "$DEX" "$WORK/classes-raw.jar"
[ -f "$DEX/classes.dex" ] || die "d8 no generó classes.dex"
ok "classes.dex"

# ─────────────────────────────────────────────────────────────────────────────
paso "5/6  Armando el APK"
# ─────────────────────────────────────────────────────────────────────────────
(cd "$DEX" && zip -q "$OUT/base.apk" classes.dex)
if command -v zipalign >/dev/null 2>&1; then
  zipalign -f -p 4 "$OUT/base.apk" "$OUT/aligned.apk"
  ok "alineado (zipalign)"
else
  cp "$OUT/base.apk" "$OUT/aligned.apk"
  aviso "sin zipalign (es opcional, igual que en Luis Agent)"
fi
arsc="$(unzip -v "$OUT/aligned.apk" resources.arsc 2>/dev/null || true)"
if grep -q 'Defl' <<<"$arsc"; then
  die "resources.arsc quedó comprimido: Android 11+ no instalaría el APK."
fi
ok "resources.arsc sin comprimir"

# ─────────────────────────────────────────────────────────────────────────────
paso "6/6  Firmando (apksigner v1 + v2 + v3)"
# ─────────────────────────────────────────────────────────────────────────────
"$SIGNER" sign --ks "$KS" --ks-key-alias "$KS_ALIAS" \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --min-sdk-version "$MIN_SDK" \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --out "$WORK/$APP.apk" "$OUT/aligned.apk"
rm -f "$WORK/$APP.apk.idsig"
if "$SIGNER" verify --min-sdk-version "$MIN_SDK" "$WORK/$APP.apk" >/dev/null 2>&1; then
  ok "firma verificada"
else
  aviso "no pude verificar la firma con '$SIGNER verify' (si instala, no pasa nada)"
fi

DESTINO=""
for d in /storage/emulated/0/Download "$HOME/storage/downloads"; do
  if [ -d "$d" ] && [ -w "$d" ]; then DESTINO="$d"; break; fi
done
if [ -n "$DESTINO" ] && cp -f "$WORK/$APP.apk" "$DESTINO/$APP.apk"; then
  ok "copia en Descargas: $DESTINO/$APP.apk"
else
  aviso "No pude copiarlo a Descargas (¿falta termux-setup-storage?)."
fi

trap - ERR
printf '\n%s✔ Listo:%s %s (%s KB)\n' "$V" "$X" "$WORK/$APP.apk" "$(( $(wc -c < "$WORK/$APP.apk") / 1024 ))"
echo "  Instálalo abriéndolo desde Descargas, o con:  termux-open $WORK/$APP.apk"

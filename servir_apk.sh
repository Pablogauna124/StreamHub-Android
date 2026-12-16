#!/usr/bin/env bash
APK_DIR="$HOME/StreamHub-Android/app/build/outputs/apk/debug"
APK_FILE="$APK_DIR/app-debug.apk"
PORT=8000

if [ ! -f "$APK_FILE" ]; then
    echo "ERROR: No existe $APK_FILE. Compila primero con assembleDebug."
    exit 1
fi

IP_LOCAL=$(ip -4 route get 1.1.1.1 2>/dev/null | awk '{for(i=1;i<=NF;i++) if ($i=="src") print $(i+1)}' | head -n1)
[ -z "$IP_LOCAL" ] && IP_LOCAL=$(hostname -I | awk '{print $1}')

echo "=========================================="
echo "Descarga el APK desde tu celular o TV en:"
echo "  http://${IP_LOCAL}:${PORT}/app-debug.apk"
echo "Presiona Ctrl + C para cerrar al terminar."
echo "=========================================="

cd "$APK_DIR" && python3 -m http.server "$PORT"

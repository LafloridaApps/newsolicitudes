#!/usr/bin/env bash
set -Eeuo pipefail

[[ $(hostname -s) == server-app ]]
here=$(cd "$(dirname "$0")" && pwd)
base=/opt/qa-replica
imagen=${1:?Imagen de backend ya validada}
respaldo=${2:?Directorio de respaldo verificado}
compose=$base/compose.json
service=new-solicitudes-container
qnap=/mnt/permisos-fac/app-feriados/server-app/documentos
config=$base/feriados-storage-config

umask 077
test -f "$respaldo/SHA256SUMS"
(cd "$respaldo" && sha256sum --check --status SHA256SUMS)
docker image inspect "$imagen" >/dev/null
test "$(findmnt -n -o SOURCE,FSTYPE -T "$qnap")" = '//192.168.10.77/Permisos_FAC cifs'
python3 "$here/verificar-referencias.py" "$qnap" > "$respaldo/referencias.json"
install -d -m 0755 "$config"
install -m 0755 "$here/feriados-qnap-montaje.sh" "$config"
install -m 0644 "$here"/feriados-storage-*.service "$here"/feriados-storage-*.timer /etc/systemd/system/
systemctl daemon-reload
systemctl enable --now feriados-storage-preparar.service
systemctl start feriados-storage-conectar.service
systemctl enable --now feriados-storage-conectar.timer

docker exec -i -e MYSQL_PWD qa-mysql mysql -uroot solicitudes < "$here/../../docs/sql/cola-documentos.sql"
stage=$(mktemp "$base/.compose-feriados.XXXXXX")
cp -a "$compose" "$respaldo/compose-antes-corte.json"
python3 "$here/configurar-compose.py" "$compose" "$stage" "$imagen"
docker compose -p qa-intranet -f "$stage" config --quiet
cmd=(docker compose -p qa-intranet -f "$compose")
restore() {
    trap - ERR
    mv -f "$stage" "$respaldo/compose-fallido.json" 2>/dev/null || true
    cp -a "$respaldo/compose-antes-corte.json" "$compose"
    "${cmd[@]}" up -d --no-deps --no-build --force-recreate "$service"
}
trap restore ERR
"${cmd[@]}" stop "$service"
python3 "$here/copiar-documentos.py" /mnt/permisos-fac/documentos "$qnap" > "$respaldo/inventario-corte.jsonl"
test -z "$(grep -F '"estado": "conflicto"' "$respaldo/inventario-corte.jsonl" || true)"
mv -f "$stage" "$compose"
"${cmd[@]}" up -d --no-deps --no-build --force-recreate "$service"
ready=false
for _ in {1..50}; do
    if curl -fsS http://127.0.0.1:8081/actuator/health 2>/dev/null | grep -q '"status":"UP"'; then
        ready=true
        break
    fi
    sleep 2
done
$ready
docker exec "$service" sh -ec '
    destino=/home/desarrollo/rrhh/documentos
    test -s "$destino/historico-10.49/documents/1509/solicitudes.docx"
    test -w /var/lib/feriados/cola
    archivo=$(mktemp "$destino/.feriados-prueba.XXXXXX")
    printf prueba > "$archivo"
    test "$(cat "$archivo")" = prueba
    rm "$archivo"
'
test "$(curl -fsS 'http://127.0.0.1:8081/solicitudes/decretos/documento?id=1509' | sha256sum)" = "$(sha256sum "$qnap/historico-10.49/documents/1509/solicitudes.docx" | awk '{print $1 "  -"}')"
trap - ERR
echo "Contingencia activa en $imagen"

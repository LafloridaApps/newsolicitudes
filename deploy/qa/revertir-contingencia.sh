#!/usr/bin/env bash
set -Eeuo pipefail

[[ $(hostname -s) == server-app ]]
here=$(cd "$(dirname "$0")" && pwd)
base=/opt/qa-replica
respaldo=${1:?Directorio del respaldo de activación}
compose=$base/compose.json
service=new-solicitudes-container
qnap=/mnt/permisos-fac
actual=$qnap/app-feriados/server-app/documentos
anterior=$qnap/documentos
guardia=$(mktemp "$base/.compose-contingencia.XXXXXX")
cmd=(docker compose -p qa-intranet -f "$compose")
umask 077

test "$(findmnt -n -o SOURCE,FSTYPE -T "$actual")" = '//192.168.10.77/Permisos_FAC cifs'
test -f "$respaldo/compose-antes-corte.json"
cp -a "$compose" "$guardia"

restaurar_contingencia() {
    trap - ERR
    cp -a "$guardia" "$compose"
    "${cmd[@]}" up -d --no-deps --no-build --force-recreate "$service"
}

trap restaurar_contingencia ERR
"${cmd[@]}" stop "$service"
pendientes=$(docker exec -e MYSQL_PWD qa-mysql mysql -uroot -NB solicitudes -e 'SELECT COUNT(*) FROM cola_documentos;')
if [[ "$pendientes" != 0 ]]; then
    echo "Reversión detenida: quedan $pendientes entradas de cola por conciliar." >&2
    false
fi
python3 "$here/copiar-documentos.py" "$actual" "$anterior" > "$respaldo/inventario-reversion.jsonl"
if grep -Fq '"estado": "conflicto"' "$respaldo/inventario-reversion.jsonl"; then
    echo "Reversión detenida: hay archivos diferentes en la misma ruta." >&2
    false
fi
python3 "$here/verificar-referencias.py" "$anterior" > "$respaldo/referencias-reversion.json"
cp -a "$respaldo/compose-antes-corte.json" "$compose"
"${cmd[@]}" up -d --no-deps --no-build --force-recreate "$service"
for _ in {1..50}; do
    if curl -fsS http://127.0.0.1:8081/actuator/health 2>/dev/null | grep -q '"status":"UP"'; then
        trap - ERR
        rm -f "$guardia"
        echo "Contenedor anterior operativo."
        exit
    fi
    sleep 2
done
false

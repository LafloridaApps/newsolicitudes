#!/usr/bin/env bash
set -euo pipefail

[[ $(hostname -s) == Srv-Intranet ]]
padre=/srv/feriados-storage
destino=$padre/rrhh
smb=/mnt/permisos-fac
recurso=//192.168.10.77/Permisos_FAC
origen=$smb/app-feriados/produccion/rrhh

case "${1:-}" in
    preparar)
        install -d -m 0700 /var/lib/feriados/cola
        if ! mountpoint -q "$padre"; then
            install -d -m 0755 "$destino"
            mount --bind "$padre" "$padre"
            mount --make-rprivate "$padre"
        fi
        mount -o remount,bind,ro "$padre"
        mount --make-rshared "$padre"
        ;;
    conectar)
        mountpoint -q "$padre"
        if mountpoint -q "$destino"; then
            findmnt -rn -M "$destino" -o FSTYPE | grep -Fxq cifs
            exit
        fi
        if ! findmnt -rn -M "$smb" -o SOURCE,FSTYPE | grep -Fxq "$recurso cifs"; then
            mount -t cifs "$recurso" "$smb" -o credentials=/etc/samba/feriados-produccion.cred,domainauto,vers=3.0,nosuid,nodev,noexec
        fi
        findmnt -rn -M "$smb" -o SOURCE,FSTYPE | grep -Fxq "$recurso cifs"
        test -d "$origen"
        mount --bind "$origen" "$destino"
        ;;
    *) exit 2 ;;
esac
